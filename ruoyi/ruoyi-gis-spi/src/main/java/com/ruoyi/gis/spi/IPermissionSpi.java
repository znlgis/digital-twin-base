package com.ruoyi.gis.spi;

import com.ruoyi.gis.spi.dto.*;
import com.ruoyi.gis.spi.exception.SpiException;

/**
 * 图层数据权限契约：读判定、写判定、批量过滤。
 *
 * <p>业务叠加房间成员权限后做最终判定；平台侧判定为最终防线</p>
 * <p>（V1.2 §9.10）。</p>
 *
 * <p>接口编号 SPI-10；约定超时 1 秒（V1.2 §6.15.2 表 6-10）。</p>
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
public interface IPermissionSpi {


    /**
     * 判定用户是否可读某图层。
     *
     * @param userId 用户 ID
     * @param layerId 图层 ID
     * @return 可读为 true
     * @throws SpiException 数据库异常（5001）
     */
    Boolean canRead(Long userId, Long layerId);

    /**
     * 判定用户是否可写某图层。
     *
     * @param userId 用户 ID
     * @param layerId 图层 ID
     * @return 可写为 true
     */
    Boolean canWrite(Long userId, Long layerId);

    /**
     * 批量过滤出可读图层。
     *
     * @param query 用户与候选图层集合
     * @return 可读图层集合，无则空集合
     */
    java.util.List<Long> filterLayerIds(LayerPermissionQuery query);
}
