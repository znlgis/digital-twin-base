package com.ruoyi.gis.spi.impl;

import com.ruoyi.gis.domain.GisFeatureSaveResult;
import com.ruoyi.gis.domain.GisFeatureVo;
import com.ruoyi.gis.service.GisFeatureService;
import com.ruoyi.gis.spatial.impl.CrsTransformFacade;
import com.ruoyi.gis.spi.IFeatureSpi;
import com.ruoyi.gis.spi.dto.FeatureBatchCmd;
import com.ruoyi.gis.spi.dto.FeatureDto;
import com.ruoyi.gis.spi.dto.FeaturePage;
import com.ruoyi.gis.spi.dto.FeatureQuery;
import com.ruoyi.gis.spi.dto.FeatureSaveResult;
import com.ruoyi.gis.spi.dto.FeatureUpdateCmd;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * SPI-02 要素契约实现。
 *
 * <p>契约用 WKT 表达几何，平台服务用 GeoJSON Map 表达，转换统一在
 * {@link CrsTransformFacade} 内完成，避免两处各写一套。</p>
 *
 * @author 项目实施组
 */
@Service
public class FeatureSpiImpl implements IFeatureSpi {

    /** 单次批量上限（V1.2 §6.15.1） */
    private static final int MAX_BATCH = 1000;

    private final GisFeatureService featureService;
    private final CrsTransformFacade crsFacade;

    public FeatureSpiImpl(GisFeatureService featureService, CrsTransformFacade crsFacade) {
        this.featureService = featureService;
        this.crsFacade = crsFacade;
    }

    @Override
    public FeatureSaveResult batchSave(FeatureBatchCmd cmd) {
        if (cmd.getFeatures().size() > MAX_BATCH) {
            throw new IllegalArgumentException("单次批量上限 " + MAX_BATCH + " 条");
        }
        List<GisFeatureVo> vos = new ArrayList<>(cmd.getFeatures().size());
        for (FeatureDto dto : cmd.getFeatures()) {
            vos.add(toVo(dto, cmd.getSrid(), "UPSERT"));
        }
        GisFeatureSaveResult result = SpiExceptionMapper.call(
                () -> featureService.batchSave(cmd.getLayerId(), vos));
        List<String> failedUuids = new ArrayList<>();
        List<String> messages = new ArrayList<>();
        for (GisFeatureSaveResult.Item item : result.getItems()) {
            if (!item.isOk()) {
                failedUuids.add(item.getFeatureUuid() == null ? "" : item.getFeatureUuid());
                messages.add(item.getMsg() == null ? "" : item.getMsg());
            }
        }
        return new FeatureSaveResult(result.getSaved() + result.getUpdated(), result.getFailed(),
                failedUuids, messages);
    }

    @Override
    public Boolean update(FeatureUpdateCmd cmd) {
        GisFeatureVo vo = new GisFeatureVo();
        vo.setOp("UPDATE");
        vo.setFeatureUuid(cmd.getFeatureUuid());
        if (cmd.getWkt() != null && !cmd.getWkt().isBlank()) {
            vo.setGeometry(crsFacade.toGeoJsonMap(crsFacade.parseWkt(cmd.getWkt())));
        }
        vo.setProperties(new java.util.LinkedHashMap<>(cmd.getProps()));
        GisFeatureSaveResult result = SpiExceptionMapper.call(
                () -> featureService.batchSave(cmd.getLayerId(), List.of(vo)));
        return result.getFailed() == 0;
    }

    @Override
    public Integer delete(Long layerId, List<String> featureUuids) {
        if (featureUuids == null || featureUuids.isEmpty()) {
            return 0;
        }
        if (featureUuids.size() > MAX_BATCH) {
            throw new IllegalArgumentException("单次批量上限 " + MAX_BATCH + " 条");
        }
        int affected = 0;
        for (String uuid : featureUuids) {
            affected += SpiExceptionMapper.call(() -> featureService.delete(layerId, uuid));
        }
        return affected;
    }

    @Override
    public FeaturePage page(FeatureQuery query) {
        int pageNum = query.getPageNum() == null || query.getPageNum() < 1 ? 1 : query.getPageNum();
        int pageSize = query.getPageSize() == null || query.getPageSize() < 1 ? 20 : query.getPageSize();
        if (pageSize > 500) {
            throw new IllegalArgumentException("pageSize 上限为 500");
        }
        int offset = (pageNum - 1) * pageSize;
        List<GisFeatureVo> rows = SpiExceptionMapper.call(
                () -> featureService.page(query.getLayerId(), pageSize, offset));
        List<FeatureDto> dtos = new ArrayList<>(rows.size());
        for (GisFeatureVo vo : rows) {
            dtos.add(new FeatureDto(vo.getFeatureUuid(), crsFacade.toWkt(vo.getGeometry()),
                    vo.getProperties() == null ? null : new java.util.LinkedHashMap<>(vo.getProperties())));
        }
        long total = SpiExceptionMapper.call(() -> featureService.count(query.getLayerId()));
        return new FeaturePage(total, pageNum, pageSize, dtos);
    }

    @Override
    public Long count(Long layerId) {
        return SpiExceptionMapper.call(() -> featureService.count(layerId));
    }

    /**
     * 契约要素 → 平台要素。
     *
     * @param dto  契约要素
     * @param srid 坐标系
     * @param op   操作类型
     * @return 平台要素
     */
    private GisFeatureVo toVo(FeatureDto dto, Integer srid, String op) {
        GisFeatureVo vo = new GisFeatureVo();
        vo.setOp(op);
        vo.setFeatureUuid(dto.getFeatureUuid());
        if (dto.getWkt() != null && !dto.getWkt().isBlank()) {
            vo.setGeometry(crsFacade.toGeoJsonMap(crsFacade.parseWkt(dto.getWkt())));
        }
        if (dto.getProps() != null && !dto.getProps().isEmpty()) {
            vo.setProperties(new java.util.LinkedHashMap<>(dto.getProps()));
        }
        return vo;
    }
}
