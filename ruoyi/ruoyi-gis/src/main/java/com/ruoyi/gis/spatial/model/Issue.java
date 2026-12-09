package com.ruoyi.gis.spatial.model;

/**
 * 几何校验问题条目。
 *
 * @author 项目实施组
 */
public class Issue {

    /** 问题码，与 GisErrorCode 业务码或几何规则码对应 */
    private String code;

    /** 要素序号，-1 表示图层级问题 */
    private int featureIndex = -1;

    /** 问题描述 */
    private String message;

    /** 严重级别 */
    private Severity severity = Severity.ERROR;

    public Issue() {
    }

    public Issue(String code, int featureIndex, String message, Severity severity) {
        this.code = code;
        this.featureIndex = featureIndex;
        this.message = message;
        this.severity = severity;
    }

    /**
     * 构造图层级问题。
     *
     * @param code    问题码
     * @param message 描述
     * @param severity 级别
     * @return 问题条目
     */
    public static Issue layerLevel(String code, String message, Severity severity) {
        return new Issue(code, -1, message, severity);
    }

    /**
     * 构造要素级问题。
     *
     * @param code         问题码
     * @param featureIndex 要素序号
     * @param message      描述
     * @param severity     级别
     * @return 问题条目
     */
    public static Issue featureLevel(String code, int featureIndex, String message, Severity severity) {
        return new Issue(code, featureIndex, message, severity);
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public int getFeatureIndex() {
        return featureIndex;
    }

    public void setFeatureIndex(int featureIndex) {
        this.featureIndex = featureIndex;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public Severity getSeverity() {
        return severity;
    }

    public void setSeverity(Severity severity) {
        this.severity = severity;
    }

    @Override
    public String toString() {
        return "Issue{" + code + ", feature=" + featureIndex + ", " + severity + '}';
    }
}
