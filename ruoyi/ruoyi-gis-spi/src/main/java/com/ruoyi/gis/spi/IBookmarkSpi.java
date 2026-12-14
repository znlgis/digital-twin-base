package com.ruoyi.gis.spi;

import com.ruoyi.gis.spi.dto.*;
import com.ruoyi.gis.spi.exception.SpiException;

/**
 * 视图快照契约：保存、恢复、列表。
 *
 * <p>业务建房时取初始视图、方案发布时定位场景都走本接口。</p>
 *
 * <p>接口编号 SPI-06；约定超时 3 秒（V1.2 §6.15.2 表 6-10）。</p>
 *
 * <p><b>实现约定</b>：实现类在平台实现模块（ruoyi-gis）内以 @Service 暴露，
 * 业务模块通过构造器注入使用；同进程时为本地实现，独立部署时替换为 HTTP 适配器，
 * 业务代码不感知差异（V1.2 §3.11.1）。</p>
 *
 * <p><b>异常约定</b>：只抛 {@link SpiException}（业务错误码）与
 * {@link IllegalArgumentException}（参数非法），不抛受检异常、不吞异常。</p>
 *
 * @author 项目实施组
 */
public interface IBookmarkSpi {


    /**
     * 保存视图快照。
     *
     * @param cmd 名称与视图状态 JSON
     * @return 书签视图对象
     * @throws SpiException 数据库异常（5001）
     */
    BookmarkVO save(BookmarkCmd cmd);

    /**
     * 读取视图快照用于恢复。
     *
     * @param bookmarkId 书签 ID
     * @return 书签视图对象，不存在时返回 null
     */
    BookmarkVO restore(Long bookmarkId);

    /**
     * 列出某用户的视图快照。
     *
     * @param ownerId 用户 ID，可空表示全部
     * @return 书签列表，无数据时为空集合
     */
    java.util.List<BookmarkVO> list(Long ownerId);
}
