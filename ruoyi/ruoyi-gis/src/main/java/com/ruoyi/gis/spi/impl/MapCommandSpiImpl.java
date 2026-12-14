package com.ruoyi.gis.spi.impl;

import com.ruoyi.gis.spi.IMapCommandSpi;
import com.ruoyi.gis.spi.dto.HighlightCommandCmd;
import com.ruoyi.gis.spi.dto.MapCommand;
import com.ruoyi.gis.spi.dto.ViewCommandCmd;
import com.ruoyi.gis.spi.exception.SpiErrorCode;
import com.ruoyi.gis.spi.exception.SpiException;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * SPI-11 地图指令契约实现。
 *
 * <p>只生成信封，不操作地图：信封结构对齐宿主页 postMessage 契约
 * （{@code v / type / seq / ts / payload}，见 V1.2 §7.4.2），前端据此执行。</p>
 *
 * <p><b>为什么 seq 由调用方或 0 占位</b>：地图消息序号归前端通道所有，
 * 服务端无法保证单调递增；这里写 0 表示“未占用”，避免与前端序号冲突。</p>
 *
 * @author 项目实施组
 */
@Service
public class MapCommandSpiImpl implements IMapCommandSpi {

    /** 信封版本 */
    private static final Integer ENVELOPE_VERSION = 1;

    @Override
    public MapCommand viewCommand(ViewCommandCmd cmd) {
        if (cmd.getCenterX() == null || cmd.getCenterY() == null || cmd.getSrid() == null) {
            throw new SpiException(SpiErrorCode.GEOMETRY_INVALID, "中心点与 srid 均为必填");
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("centerX", cmd.getCenterX());
        payload.put("centerY", cmd.getCenterY());
        payload.put("srid", cmd.getSrid());
        payload.put("zoom", cmd.getZoom());
        payload.put("basemapCode", cmd.getBasemapCode());
        return envelope("map.view.locate", payload);
    }

    @Override
    public MapCommand highlightCommand(HighlightCommandCmd cmd) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("layerId", cmd.getLayerId());
        payload.put("featureUuid", cmd.getFeatureUuid());
        payload.put("durationMs", cmd.getDurationMs() == null ? 3000 : cmd.getDurationMs());
        return envelope("map.feature.highlight", payload);
    }

    /**
     * 组装指令信封。
     *
     * @param type    指令类型
     * @param payload 载荷
     * @return 信封
     */
    private MapCommand envelope(String type, Map<String, Object> payload) {
        return new MapCommand(ENVELOPE_VERSION, type, 0L, System.currentTimeMillis(), payload);
    }
}
