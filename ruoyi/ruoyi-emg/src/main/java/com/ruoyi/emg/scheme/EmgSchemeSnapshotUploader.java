package com.ruoyi.emg.scheme;

import com.ruoyi.emg.collab.EmgDataSourceContext;
import com.ruoyi.emg.domain.enums.EmgSnapshotStatus;
import com.ruoyi.emg.mapper.EmgSchemeVersionMapper;
import com.ruoyi.emg.service.spi.EmgAssetSpiAdapter;
import com.ruoyi.gis.spi.dto.AssetUploadCmd;
import com.ruoyi.gis.spi.dto.AssetVO;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;

/**
 * 版本快照文件的异步上传器（E701 的第 5 步）。
 *
 * <p>依据：详设 §6.8「先冻结图形快照 → 写版本记录 → <b>异步</b>上传快照文件」与
 * §8.6 表 8-7 第 5—6 步「经 SPI-05 上传快照文件；失败转本地暂存并标记待补」，
 * 以及表 8-8「快照上传失败 → 标记待补，允许下载为空；补偿任务重传」。</p>
 *
 * <h3>为什么必须是异步</h3>
 * <p>20MB 的快照上传在对象存储正常时也要数秒，同步等待会让归档接口的 P95 直接超出
 * 「1 秒内返回版本号」的交互预期；而归档的核心成果是<b>版本记录</b>（快照正文在库内），
 * 文件只是下载副本。先返回版本号、后补文件，是唯一能同时满足「归档不丢」与「接口快」的次序。</p>
 *
 * <h3>为什么在事务提交后提交任务</h3>
 * <p>若在事务内提交任务，worker 线程可能在版本记录提交前就去回填
 * {@code snapshot_path}，此时 UPDATE 影响 0 行且不会报错，表现为「归档成功但文件永远待补」。
 * 这里用 {@link TransactionSynchronizationManager#registerSynchronization} 把提交
 * 挂到 afterCommit；没有事务（单元测试直接调用）时立即提交。</p>
 *
 * <h3>为什么失败不抛给调用方</h3>
 * <p>异步任务的调用栈已经不在请求线程上，抛异常只会变成一条无人接收的日志。
 * 失败的处理是「把版本置 PENDING + 登记待补偿」，由运维/补偿任务重传（表 8-8）。
 * 上传器<b>不自动重试</b>：对象存储故障通常持续数分钟，立即重试只会放大压力。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgSchemeSnapshotUploader {

    private static final Logger log = LoggerFactory.getLogger(EmgSchemeSnapshotUploader.class);

    /** 线程数：上传是 IO 等待型，2 个线程足够覆盖归档峰值，又不至于打满对象存储的连接池 */
    private static final int WORKER_THREADS = 2;

    /** 有界队列：积压超过 200 个版本说明存储已经不可用，再排队只会耗尽内存 */
    private static final int QUEUE_CAPACITY = 200;

    private final EmgAssetSpiAdapter assetSpiAdapter;
    private final EmgSchemeVersionMapper versionMapper;
    private final ThreadPoolExecutor executor;

    /**
     * 构造上传器。
     *
     * @param assetSpiAdapter SPI-05 资产适配器
     * @param versionMapper   版本 Mapper（回填路径与状态）
     */
    public EmgSchemeSnapshotUploader(EmgAssetSpiAdapter assetSpiAdapter, EmgSchemeVersionMapper versionMapper) {
        this.assetSpiAdapter = assetSpiAdapter;
        this.versionMapper = versionMapper;
        AtomicInteger index = new AtomicInteger();
        this.executor = new ThreadPoolExecutor(WORKER_THREADS, WORKER_THREADS, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(QUEUE_CAPACITY), runnable -> {
                    Thread thread = new Thread(runnable, "emg-scheme-snapshot-" + index.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                }, new ThreadPoolExecutor.DiscardPolicy());
    }

    /**
     * 提交异步上传（事务提交后执行）。
     *
     * @param objectName 对象存储文件名
     * @param content    快照正文
     * @param versionId  版本 ID
     */
    public void submitAfterCommit(String objectName, String content, Long versionId) {
        Runnable task = () -> uploadNow(objectName, content, versionId);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submit(task);
                }
            });
        } else {
            submit(task);
        }
    }

    /**
     * 立即上传（供单测与补偿任务直接调用）。
     *
     * <p>成功回填路径与体积并置 READY；失败保留 PENDING 并记录原因，
     * 不抛异常——见类注释「为什么失败不抛给调用方」。</p>
     *
     * @param objectName 对象存储文件名
     * @param content    快照正文
     * @param versionId  版本 ID
     * @return 上传是否成功
     */
    public boolean uploadNow(String objectName, String content, Long versionId) {
        if (versionId == null || content == null) {
            return false;
        }
        byte[] gzip = gzip(content);
        if (gzip == null) {
            markPending(versionId, "快照压缩失败");
            return false;
        }
        try {
            AssetVO asset = assetSpiAdapter.upload(new AssetUploadCmd(objectName,
                    "application/gzip", gzip, "emg-scheme-snapshot"));
            if (asset == null || asset.getAssetId() == null) {
                markPending(versionId, "平台资产上传失败");
                return false;
            }
            String path = asset.getUrl() == null ? String.valueOf(asset.getAssetId()) : asset.getUrl();
            EmgDataSourceContext.runOnSlave(() -> versionMapper.updateSnapshotFile(versionId, path,
                    (long) gzip.length, EmgSnapshotStatus.READY.name()));
            log.info("版本快照已上传：versionId={}, assetId={}, bytes={}",
                    versionId, asset.getAssetId(), gzip.length);
            return true;
        } catch (RuntimeException e) {
            markPending(versionId, e.getMessage());
            return false;
        }
    }

    /**
     * 关闭线程池。
     *
     * <p>守护线程不阻止 JVM 退出，但单测环境会反复建容器；显式 shutdown 让线程尽快回收。</p>
     */
    @PreDestroy
    public void shutdown() {
        executor.shutdown();
    }

    /**
     * 提交到线程池。
     *
     * @param task 任务
     */
    private void submit(Runnable task) {
        try {
            executor.execute(task);
        } catch (RuntimeException e) {
            // 队列满（DiscardPolicy 不抛，但 shutdown 后 execute 会抛）时降级为同步执行，
            // 保证「归档后文件至少有一次真实尝试」而不是静默丢失
            log.warn("快照上传任务提交失败，降级为同步执行：{}", e.getMessage());
            task.run();
        }
    }

    /**
     * 标记为待补。
     *
     * @param versionId 版本 ID
     * @param reason    原因
     */
    private void markPending(Long versionId, String reason) {
        log.warn("版本快照上传失败，标记待补：versionId={}, reason={}", versionId, reason);
        try {
            EmgDataSourceContext.runOnSlave(() -> versionMapper.updateSnapshotFile(versionId, null,
                    null, EmgSnapshotStatus.PENDING.name()));
        } catch (RuntimeException e) {
            log.error("回写快照状态失败：versionId={}, cause={}", versionId, e.getMessage());
        }
    }

    /**
     * gzip 压缩。
     *
     * @param content 文本
     * @return 压缩后字节；失败返回 null
     */
    private byte[] gzip(String content) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(content.getBytes(StandardCharsets.UTF_8));
            gzip.finish();
            return out.toByteArray();
        } catch (Exception e) {
            log.warn("快照压缩失败：{}", e.getMessage());
            return null;
        }
    }
}
