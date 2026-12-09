package com.ruoyi.gis.open;

/**
 * 开放接口应用凭据（对应表 gis_open_app，§6.12）。
 *
 * @author 项目实施组
 */
public class OpenApiApp {

    private Long appId;
    private String appKey;
    private String appName;
    /** secret 的 SHA-256 哈希（原文不落库） */
    private String secretHash;
    /** 授权权限串，逗号分隔；* 表示全部 */
    private String allowedScopes;
    private Integer qpsLimit;
    /** 0 启用 1 停用 */
    private String status;
    private String delFlag;

    public Long getAppId() { return appId; }
    public void setAppId(Long appId) { this.appId = appId; }
    public String getAppKey() { return appKey; }
    public void setAppKey(String appKey) { this.appKey = appKey; }
    public String getAppName() { return appName; }
    public void setAppName(String appName) { this.appName = appName; }
    public String getSecretHash() { return secretHash; }
    public void setSecretHash(String secretHash) { this.secretHash = secretHash; }
    public String getAllowedScopes() { return allowedScopes; }
    public void setAllowedScopes(String allowedScopes) { this.allowedScopes = allowedScopes; }
    public Integer getQpsLimit() { return qpsLimit; }
    public void setQpsLimit(Integer qpsLimit) { this.qpsLimit = qpsLimit; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
}
