package com.ruoyi.gis.spi.dto;

import java.util.Map;
import java.util.Collections;

/**
 * 出图入参（SPI-07 IPrintSpi#render）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class PrintRequest {

    /** 出图模板编码，可空则用默认模板 */
    private final String templateCode;
    /** 视图状态 JSON */
    private final String viewJson;
    /** 图名 */
    private final String title;
    /** 输出格式：PNG / PDF，默认 PNG */
    private final String format;
    /** 其他选项目（比例尺、指北针、图例开关） */
    private final Map<String, Object> options;

    public PrintRequest(String templateCode, String viewJson, String title, String format, Map<String, Object> options) {
        if (viewJson == null || viewJson.isEmpty()) { throw new IllegalArgumentException("viewJson 不能为空"); }
        this.templateCode = templateCode;
        this.viewJson = viewJson;
        this.title = title;
        this.format = format;
        this.options = options == null ? java.util.Collections.emptyMap() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(options));
    }

    public String getTemplateCode() { return templateCode; }
    public String getViewJson() { return viewJson; }
    public String getTitle() { return title; }
    public String getFormat() { return format; }
    public Map<String, Object> getOptions() { return options; }
}
