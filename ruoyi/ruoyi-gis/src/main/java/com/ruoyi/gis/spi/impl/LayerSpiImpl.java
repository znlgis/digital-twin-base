package com.ruoyi.gis.spi.impl;

import com.ruoyi.gis.domain.GisLayer;
import com.ruoyi.gis.service.GisLayerService;
import com.ruoyi.gis.spi.ILayerSpi;
import com.ruoyi.gis.spi.dto.LayerRegisterCmd;
import com.ruoyi.gis.spi.dto.LayerStyleCmd;
import com.ruoyi.gis.spi.dto.LayerVO;
import com.ruoyi.gis.spi.exception.SpiErrorCode;
import com.ruoyi.gis.spi.exception.SpiException;
import org.springframework.stereotype.Service;

/**
 * SPI-01 图层契约实现。
 *
 * <p>全部委托给 {@link GisLayerService}，不重复实现注册逻辑；
 * 注册时把契约 DTO 翻译成平台实体，保持平台侧唯一写入口。</p>
 *
 * @author 项目实施组
 */
@Service
public class LayerSpiImpl implements ILayerSpi {

    private final GisLayerService layerService;

    public LayerSpiImpl(GisLayerService layerService) {
        this.layerService = layerService;
    }

    @Override
    public LayerVO registerLayer(LayerRegisterCmd cmd) {
        GisLayer layer = new GisLayer();
        layer.setLayerCode(cmd.getLayerCode());
        layer.setLayerName(cmd.getLayerName());
        layer.setLayerType("VECTOR");
        layer.setGeometryType(cmd.getGeometryType().name());
        layer.setSrid(cmd.getSrid());
        layer.setCatalogId(cmd.getCatalogId());
        layer.setStyleJson(cmd.getStyleJson());
        layer.setIsPublic(cmd.getIsPublic() == null || cmd.getIsPublic() ? "1" : "0");
        Long layerId = SpiExceptionMapper.call(() -> layerService.insertLayer(layer));
        return getLayer(layerId);
    }

    @Override
    public Boolean updateStyle(LayerStyleCmd cmd) {
        GisLayer layer = SpiExceptionMapper.call(() -> layerService.selectLayerById(cmd.getLayerId()));
        if (layer == null) {
            throw new SpiException(SpiErrorCode.LAYER_NOT_FOUND, "图层不存在：" + cmd.getLayerId());
        }
        layer.setStyleJson(cmd.getStyleJson());
        return SpiExceptionMapper.call(() -> layerService.updateLayer(layer) > 0);
    }

    @Override
    public Boolean setVisible(Long layerId, Boolean visible) {
        if (layerId == null) {
            throw new IllegalArgumentException("layerId 不能为空");
        }
        if (visible == null) {
            throw new IllegalArgumentException("visible 不能为空");
        }
        // 平台没有独立“可见”列：显隐由前端按 status 与授权组合决定；
        // 这里用 status 表达服务级可见性（停用即不发布服务）。
        return SpiExceptionMapper.call(() -> layerService.updateLayerStatus(layerId, visible ? "0" : "1") > 0);
    }

    @Override
    public LayerVO getLayer(Long layerId) {
        if (layerId == null) {
            return null;
        }
        GisLayer layer = SpiExceptionMapper.call(() -> layerService.selectLayerById(layerId));
        if (layer == null) {
            return null;
        }
        return new LayerVO(layer.getLayerId(), layer.getLayerCode(), layer.getLayerName(),
                layer.getLayerType(), layer.getGeometryType(), layer.getSrid(), layer.getTableName(),
                layer.getCatalogId(), layer.getStyleJson(),
                "1".equals(layer.getIsPublic()), layer.getStatus());
    }
}
