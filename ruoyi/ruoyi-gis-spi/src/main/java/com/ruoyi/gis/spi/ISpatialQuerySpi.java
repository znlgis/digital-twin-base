package com.ruoyi.gis.spi;

import com.ruoyi.gis.spi.dto.*;
import com.ruoyi.gis.spi.exception.SpiException;

/**
 * 空间查询契约：范围、缓冲、叠加关联。
 *
 * <p>业务按影响范围筛选要素、生成影响范围面都走本接口，</p>
 * <p>不允许在业务 SQL 中写 ST_ 函数跨表统计（V1.2 §5.11.3）。</p>
 *
 * <p>接口编号 SPI-03；约定超时 5 秒（V1.2 §6.15.2 表 6-10）。</p>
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
public interface ISpatialQuerySpi {


    /**
     * 按面（绘制范围）查询。
     *
     * @param query 目标图层与查询几何
     * @return 分页结果
     * @throws SpiException 查询几何非法（2010）
     */
    FeaturePage byPolygon(SpatialQuery query);

    /**
     * 按缓冲区查询。
     *
     * @param query 目标图层、中心几何与缓冲距离
     * @return 分页结果
     * @throws SpiException 距离非法（2010）
     */
    FeaturePage byBuffer(SpatialQuery query);

    /**
     * 叠加关联查询（两图层的空间关系判定）。
     *
     * @param query 目标图层与关联几何
     * @return 分页结果
     * @throws SpiException 关系类型非法（2010）
     */
    FeaturePage intersect(SpatialQuery query);
}
