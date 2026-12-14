package com.ruoyi.gis.spi;

import com.ruoyi.gis.spi.dto.*;
import com.ruoyi.gis.spi.exception.SpiException;

/**
 * 坐标转换契约：WKT 与点。
 *
 * <p>坐标系转换只能经本接口，业务不允许自行换算（V1.2 §6.15.1）。</p>
 *
 * <p>接口编号 SPI-04；约定超时 1 秒（V1.2 §6.15.2 表 6-10）。</p>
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
public interface ICrsSpi {


    /**
     * 转换 WKT 坐标系。
     *
     * @param transform 源/目标 srid 与 WKT
     * @return 转换后的 WKT
     * @throws SpiException 坐标系无法识别（2002）
     */
    String transformWkt(WktTransform transform);

    /**
     * 转换单点坐标系。
     *
     * @param transform 源/目标 srid 与坐标
     * @return 转换后的点
     * @throws SpiException 坐标系无法识别（2002）
     */
    PointVO transformPoint(PointTransform transform);
}
