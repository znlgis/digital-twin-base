package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.log.EmgCompensationRecorder;
import com.ruoyi.gis.spi.IBookmarkSpi;
import com.ruoyi.gis.spi.dto.BookmarkCmd;
import com.ruoyi.gis.spi.dto.BookmarkVO;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * SPI-06 视图快照适配器：建房时保存初始视图、方案发布时定位场景。
 *
 * <p>依据：表 3-2——超时 3 秒、失败「方案初始视图退化为默认视图」。
 * 建房流程里这个调用是「锦上添花」：保存失败只影响首屏视图，不应该阻断建房
 * （§8.2 表 8-2 第 6 步明确「失败降级为默认视图」）。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgBookmarkSpiAdapter extends AbstractEmgSpiAdapter {

    private final ObjectProvider<IBookmarkSpi> bookmarkSpiProvider;

    /**
     * 构造适配器。
     *
     * @param invoker              SPI 执行器
     * @param compensationRecorder 待补偿登记器
     * @param bookmarkSpiProvider  平台视图快照契约实现，可缺失
     */
    public EmgBookmarkSpiAdapter(EmgSpiInvoker invoker, EmgCompensationRecorder compensationRecorder,
                                 ObjectProvider<IBookmarkSpi> bookmarkSpiProvider) {
        super(invoker, compensationRecorder);
        this.bookmarkSpiProvider = bookmarkSpiProvider;
    }

    /**
     * 保存视图快照。
     *
     * @param cmd 快照参数
     * @return 书签视图；平台不可用返回 null（调用方退化为默认视图）
     */
    public BookmarkVO save(BookmarkCmd cmd) {
        IBookmarkSpi spi = spiOrNull(bookmarkSpiProvider);
        if (spi == null) {
            compensationRecorder.record(EmgSpiCallPolicy.BOOKMARK.getSpiId(), "初始视图快照保存", "平台视图契约未装配");
            return null;
        }
        return callOrFallback(EmgSpiCallPolicy.BOOKMARK, false, "初始视图快照保存",
                () -> spi.save(cmd), () -> null);
    }

    /**
     * 读取视图快照。
     *
     * @param bookmarkId 书签 ID
     * @return 书签视图；不存在或平台不可用返回 null
     */
    public BookmarkVO restore(Long bookmarkId) {
        IBookmarkSpi spi = spiOrNull(bookmarkSpiProvider);
        if (spi == null) {
            return null;
        }
        return callOrFallback(EmgSpiCallPolicy.BOOKMARK, true, "视图快照读取",
                () -> spi.restore(bookmarkId), () -> null);
    }

    /**
     * 列出视图快照。
     *
     * @param ownerId 用户 ID，可空
     * @return 书签列表；平台不可用返回空集合
     */
    public List<BookmarkVO> list(Long ownerId) {
        IBookmarkSpi spi = spiOrNull(bookmarkSpiProvider);
        if (spi == null) {
            return List.of();
        }
        return callOrFallback(EmgSpiCallPolicy.BOOKMARK, true, "视图快照列表",
                () -> spi.list(ownerId), List::of);
    }
}
