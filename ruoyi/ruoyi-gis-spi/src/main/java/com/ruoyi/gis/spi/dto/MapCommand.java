package com.ruoyi.gis.spi.dto;

import java.util.Map;
import java.util.Collections;

/**
 * 地图指令信封（SPI-11 出参）。
 *
 * <p>结构对齐宿主页 postMessage 契约：v / type / seq / ts / payload。</p>
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class MapCommand {

    /** 信封版本，固定 1 */
    private final Integer v;
    /** 指令类型，如 map.view.locate、map.feature.highlight */
    private final String type;
    /** 序号 */
    private final Long seq;
    /** 时间戳毫秒 */
    private final Long ts;
    /** 载荷 */
    private final Map<String, Object> payload;

    public MapCommand(Integer v, String type, Long seq, Long ts, Map<String, Object> payload) {
        if (v == null) { throw new IllegalArgumentException("v 不能为空"); }
        if (type == null || type.isEmpty()) { throw new IllegalArgumentException("type 不能为空"); }
        this.v = v;
        this.type = type;
        this.seq = seq;
        this.ts = ts;
        this.payload = payload == null ? java.util.Collections.emptyMap() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(payload));
    }

    public Integer getV() { return v; }
    public String getType() { return type; }
    public Long getSeq() { return seq; }
    public Long getTs() { return ts; }
    public Map<String, Object> getPayload() { return payload; }
}
