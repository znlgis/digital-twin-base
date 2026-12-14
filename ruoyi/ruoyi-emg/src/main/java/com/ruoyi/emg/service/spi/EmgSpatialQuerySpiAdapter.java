package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.log.EmgCompensationRecorder;
import com.ruoyi.gis.spi.ISpatialQuerySpi;
import com.ruoyi.gis.spi.dto.FeaturePage;
import com.ruoyi.gis.spi.dto.SpatialQuery;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * SPI-03 空间查询适配器：范围、缓冲、叠加。
 *
 * <p>依据：表 3-2——超时 5 秒、只读可重试 1 次、失败「返回空集并提示降级」。
 * 空集 + 降级提示是刻意选择：范围筛选是辅助决策功能，查不到不等于地图上真的没有，
 * 因此调用方需要把「空结果」与「查询失败」区分开——本适配器通过返回值无法区分，
 * 所以失败时会登记待补偿；前端从房间事件的 log 中能看到降级记录（P3 接入）。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgSpatialQuerySpiAdapter extends AbstractEmgSpiAdapter {

    private final ObjectProvider<ISpatialQuerySpi> spatialQuerySpiProvider;

    /**
     * 构造适配器。
     *
     * @param invoker                SPI 执行器
     * @param compensationRecorder   待补偿登记器
     * @param spatialQuerySpiProvider 平台空间查询契约实现，可缺失
     */
    public EmgSpatialQuerySpiAdapter(EmgSpiInvoker invoker, EmgCompensationRecorder compensationRecorder,
                                     ObjectProvider<ISpatialQuerySpi> spatialQuerySpiProvider) {
        super(invoker, compensationRecorder);
        this.spatialQuerySpiProvider = spatialQuerySpiProvider;
    }

    /**
     * 按面查询。
     *
     * @param query 查询条件
     * @return 分页结果；平台不可用返回空页
     */
    public FeaturePage byPolygon(SpatialQuery query) {
        ISpatialQuerySpi spi = spiOrNull(spatialQuerySpiProvider);
        if (spi == null) {
            return emptyPage(query);
        }
        return callOrFallback(EmgSpiCallPolicy.SPATIAL_QUERY, true, "按面范围查询",
                () -> spi.byPolygon(query), () -> emptyPage(query));
    }

    /**
     * 按缓冲区查询。
     *
     * @param query 查询条件
     * @return 分页结果；平台不可用返回空页
     */
    public FeaturePage byBuffer(SpatialQuery query) {
        ISpatialQuerySpi spi = spiOrNull(spatialQuerySpiProvider);
        if (spi == null) {
            return emptyPage(query);
        }
        return callOrFallback(EmgSpiCallPolicy.SPATIAL_QUERY, true, "缓冲区查询",
                () -> spi.byBuffer(query), () -> emptyPage(query));
    }

    /**
     * 叠加关联查询。
     *
     * @param query 查询条件
     * @return 分页结果；平台不可用返回空页
     */
    public FeaturePage intersect(SpatialQuery query) {
        ISpatialQuerySpi spi = spiOrNull(spatialQuerySpiProvider);
        if (spi == null) {
            return emptyPage(query);
        }
        return callOrFallback(EmgSpiCallPolicy.SPATIAL_QUERY, true, "叠加关联查询",
                () -> spi.intersect(query), () -> emptyPage(query));
    }

    /**
     * 按入参回显分页元信息，便于前端区分「查询失败的空页」与「正常的空页」中的分页参数。
     *
     * @param query 查询条件，可为空
     * @return 空页
     */
    private FeaturePage emptyPage(SpatialQuery query) {
        int pageNum = query == null || query.getPageNum() == null ? 1 : query.getPageNum();
        int pageSize = query == null || query.getPageSize() == null ? 50 : query.getPageSize();
        return new FeaturePage(0L, pageNum, pageSize, List.of());
    }
}
