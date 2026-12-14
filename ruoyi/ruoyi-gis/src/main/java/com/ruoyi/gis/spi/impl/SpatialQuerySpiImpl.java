package com.ruoyi.gis.spi.impl;

import com.ruoyi.gis.search.SpatialSearchService;
import com.ruoyi.gis.spi.ISpatialQuerySpi;
import com.ruoyi.gis.spi.dto.FeatureDto;
import com.ruoyi.gis.spi.dto.FeaturePage;
import com.ruoyi.gis.spi.dto.SpatialQuery;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * SPI-03 空间查询契约实现。
 *
 * <p>全部委托 {@link SpatialSearchService}，与 REST 检索共用同一条 SQL 管道，
 * 避免 SPI 侧另写一套 ST_ 函数导致结果口径不一致（V1.2 §5.11.3）。</p>
 *
 * @author 项目实施组
 */
@Service
public class SpatialQuerySpiImpl implements ISpatialQuerySpi {

    private final SpatialSearchService searchService;

    public SpatialQuerySpiImpl(SpatialSearchService searchService) {
        this.searchService = searchService;
    }

    @Override
    public FeaturePage byPolygon(SpatialQuery query) {
        Map<String, Object> raw = SpiExceptionMapper.call(() ->
                searchService.searchWithin(query.getWkt(),
                        query.getRelation() == null ? "intersects" : query.getRelation().toLowerCase(java.util.Locale.ROOT),
                        query.getLayerIds()));
        return toPage(raw);
    }

    @Override
    public FeaturePage byBuffer(SpatialQuery query) {
        Double radius = query.getBufferDistance();
        Map<String, Object> raw = SpiExceptionMapper.call(() ->
                searchService.searchBuffer(query.getWkt(), radius, query.getLayerIds()));
        return toPage(raw);
    }

    @Override
    public FeaturePage intersect(SpatialQuery query) {
        if (query.getLayerIds().size() < 2) {
            throw new IllegalArgumentException("叠加查询至少需要两个图层");
        }
        Long primary = query.getLayerIds().get(0);
        List<Long> related = new ArrayList<>(query.getLayerIds().subList(1, query.getLayerIds().size()));
        Map<String, Object> raw = SpiExceptionMapper.call(() ->
                searchService.searchOverlay(primary, related,
                        query.getRelation() == null ? "intersects" : query.getRelation().toLowerCase(java.util.Locale.ROOT)));
        return toPage(raw);
    }

    /**
     * 平台检索结果 → 契约分页。
     *
     * <p>平台检索返回 {@code items} 数组，元素含 layerId / featureUuid / properties；
     * 这里只做结构与类型转换，不改变条数与顺序。</p>
     *
     * @param raw 平台检索结果
     * @return 契约分页
     */
    @SuppressWarnings("unchecked")
    private FeaturePage toPage(Map<String, Object> raw) {
        List<FeatureDto> rows = new ArrayList<>();
        Object items = raw == null ? null : raw.get("items");
        if (items instanceof List<?> list) {
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> m)) {
                    continue;
                }
                Object uuid = m.get("featureUuid");
                Object geom = m.get("wkt");
                Object props = m.get("properties");
                rows.add(new FeatureDto(
                        uuid == null ? null : String.valueOf(uuid),
                        geom == null ? null : String.valueOf(geom),
                        props instanceof Map<?, ?> pm ? new java.util.LinkedHashMap<>((Map<String, Object>) pm) : Collections.emptyMap()));
            }
        }
        long total = raw != null && raw.get("total") instanceof Number n ? n.longValue() : rows.size();
        return new FeaturePage(total, 1, rows.size() == 0 ? 20 : rows.size(), rows);
    }
}
