package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.log.EmgCompensationRecorder;
import com.ruoyi.gis.spi.IFeatureSpi;
import com.ruoyi.gis.spi.dto.FeatureBatchCmd;
import com.ruoyi.gis.spi.dto.FeaturePage;
import com.ruoyi.gis.spi.dto.FeatureQuery;
import com.ruoyi.gis.spi.dto.FeatureSaveResult;
import com.ruoyi.gis.spi.dto.FeatureUpdateCmd;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * SPI-02 要素适配器：标绘成果物化为平台要素。
 *
 * <p>依据：表 3-2——超时 10 秒、不重试、失败「转异步任务后补偿」。
 * 批量写单次上限 1000 条（V1.2 §6.15.1），因此这里对入参做一次上限校验：
 * 让契约的约束在业务侧也被表达出来，避免把 1001 条交给平台后才收到一个语义模糊的异常。</p>
 *
 * <h3>为什么批量保存失败要抛</h3>
 * 物化是「方案归档」的最后一步，失败必须让调用方知道本次归档没有完成（否则方案状态会
 * 停在「已归档但图层没有要素」）。与 SPI-01 不同，这里没有「部分成功可接受」的语义，
 * 因此登记补偿后仍抛出 6032，让上层把方案标记为失败并提示重试。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgFeatureSpiAdapter extends AbstractEmgSpiAdapter {

    /** 契约规定的单次批量上限 */
    private static final int MAX_BATCH = 1000;

    private final ObjectProvider<IFeatureSpi> featureSpiProvider;

    /**
     * 构造适配器。
     *
     * @param invoker              SPI 执行器
     * @param compensationRecorder 待补偿登记器
     * @param featureSpiProvider   平台要素契约实现，可缺失
     */
    public EmgFeatureSpiAdapter(EmgSpiInvoker invoker, EmgCompensationRecorder compensationRecorder,
                                ObjectProvider<IFeatureSpi> featureSpiProvider) {
        super(invoker, compensationRecorder);
        this.featureSpiProvider = featureSpiProvider;
    }

    /**
     * 批量写入要素。
     *
     * @param cmd 批量命令
     * @return 逐条结果
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 条数超限抛 6110；平台不可用抛 6032
     */
    public FeatureSaveResult batchSave(FeatureBatchCmd cmd) {
        if (cmd.getFeatures().size() > MAX_BATCH) {
            throw new com.ruoyi.emg.domain.exception.EmgBizException(EmgErrorCode.TRANSPORT_BATCH_TOO_LARGE,
                    "单次批量写要素不得超过 " + MAX_BATCH + " 条");
        }
        IFeatureSpi spi = requireSpi();
        return callOrThrow(EmgSpiCallPolicy.FEATURE, false, "标绘成果物化", () -> spi.batchSave(cmd));
    }

    /**
     * 更新单条要素。
     *
     * @param cmd 更新命令
     * @return 是否成功；平台不可用返回 false 并登记补偿
     */
    public boolean update(FeatureUpdateCmd cmd) {
        IFeatureSpi spi = spiOrNull(featureSpiProvider);
        if (spi == null) {
            compensationRecorder.record(EmgSpiCallPolicy.FEATURE.getSpiId(), "要素更新", "平台要素契约未装配");
            return false;
        }
        Boolean result = callOrFallback(EmgSpiCallPolicy.FEATURE, false, "要素更新",
                () -> spi.update(cmd), () -> Boolean.FALSE);
        return Boolean.TRUE.equals(result);
    }

    /**
     * 逻辑删除要素。
     *
     * @param layerId      图层 ID
     * @param featureUuids 要素 UUID 列表
     * @return 受影响条数；平台不可用返回 0 并登记补偿
     */
    public int delete(Long layerId, List<String> featureUuids) {
        IFeatureSpi spi = spiOrNull(featureSpiProvider);
        if (spi == null) {
            compensationRecorder.record(EmgSpiCallPolicy.FEATURE.getSpiId(), "要素删除", "平台要素契约未装配");
            return 0;
        }
        Integer result = callOrFallback(EmgSpiCallPolicy.FEATURE, false, "要素删除",
                () -> spi.delete(layerId, featureUuids), () -> 0);
        return result == null ? 0 : result;
    }

    /**
     * 分页查询要素（只读，失败返回空页）。
     *
     * @param query 查询条件
     * @return 分页结果；平台不可用返回空页
     */
    public FeaturePage page(FeatureQuery query) {
        IFeatureSpi spi = spiOrNull(featureSpiProvider);
        if (spi == null) {
            return emptyPage();
        }
        return callOrFallback(EmgSpiCallPolicy.FEATURE, true, "要素分页查询",
                () -> spi.page(query), this::emptyPage);
    }

    /**
     * 统计图层要素数（只读，失败返回 0）。
     *
     * @param layerId 图层 ID
     * @return 要素数；平台不可用返回 0
     */
    public long count(Long layerId) {
        IFeatureSpi spi = spiOrNull(featureSpiProvider);
        if (spi == null) {
            return 0L;
        }
        Long result = callOrFallback(EmgSpiCallPolicy.FEATURE, true, "要素计数",
                () -> spi.count(layerId), () -> 0L);
        return result == null ? 0L : result;
    }

    /**
     * 取必需的平台实现。
     *
     * @return 平台实现
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 未装配时抛 6032
     */
    private IFeatureSpi requireSpi() {
        IFeatureSpi spi = spiOrNull(featureSpiProvider);
        if (spi == null) {
            compensationRecorder.record(EmgSpiCallPolicy.FEATURE.getSpiId(), "标绘成果物化", "平台要素契约未装配");
            throw new com.ruoyi.emg.domain.exception.EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE,
                    "平台要素契约未装配，无法物化标绘成果");
        }
        return spi;
    }

    /**
     * 空分页结果。
     *
     * @return total=0 的空页
     */
    private FeaturePage emptyPage() {
        return new FeaturePage(0L, 1, 20, List.of());
    }
}
