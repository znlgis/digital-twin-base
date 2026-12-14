package com.ruoyi.gis.spi;

import com.ruoyi.gis.spi.dto.*;
import com.ruoyi.gis.spi.exception.SpiException;

/**
 * 图层契约：注册、样式更新、显隐控制、详情查询。
 *
 * <p>业务把标绘成果注册为平台图层的唯一入口。注册后要素由平台维护</p>
 * <p>feature_uuid、空间索引与发布记录，业务不得直连 lyr_* 表（V1.3 §9.6.4）。</p>
 *
 * <p>接口编号 SPI-01；约定超时 3 秒（V1.2 §6.15.2 表 6-10）。</p>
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
public interface ILayerSpi {


    /**
     * 注册图层（SPI-01）。
     *
     * @param cmd 注册参数，srid 必填
     * @return 图层视图对象
     * @throws SpiException 编码重复（2006）或几何类型非法（2010）
     */
    LayerVO registerLayer(LayerRegisterCmd cmd);

    /**
     * 更新图层样式。
     *
     * @param cmd 图层 ID 与样式 JSON
     * @return 是否更新成功
     * @throws SpiException 图层不存在（2007）
     */
    Boolean updateStyle(LayerStyleCmd cmd);

    /**
     * 设置图层显隐。
     *
     * @param layerId 图层 ID
     * @param visible 是否可见
     * @return 是否生效
     * @throws SpiException 图层不存在（2007）
     */
    Boolean setVisible(Long layerId, Boolean visible);

    /**
     * 查询图层详情。
     *
     * @param layerId 图层 ID
     * @return 图层视图对象，不存在时返回 null
     * @throws SpiException 数据库异常（5001）
     */
    LayerVO getLayer(Long layerId);
}
