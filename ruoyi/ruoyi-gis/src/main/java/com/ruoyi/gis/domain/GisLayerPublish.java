package com.ruoyi.gis.domain;

import java.util.Date;

/**
 * 服务发布记录（对应表 gis_layer_publish）。
 *
 * <p>依据：详细设计 §6.3.9 / §6.5（API-110 发布、API-111 发布记录）。
 * 一条记录 = 一次发布尝试；{@code offlineTime} 为空表示当前有效。</p>
 *
 * @author 项目实施组
 */
public class GisLayerPublish {

    /** 发布记录 ID */
    private Long publishId;
    /** 图层 ID */
    private Long layerId;
    /** 服务类型：MVT / WMS / WMTS / TILES3D / TERRAIN */
    private String serviceType;
    /** 服务地址 */
    private String serviceUrl;
    /** 发布坐标系 */
    private Integer srid;
    /** 服务版本（同一图层内唯一） */
    private String version;
    /** 状态：0 发布中 1 已发布 2 已下线 3 发布失败 */
    private String publishStatus;
    /** 发布时间 */
    private Date publishTime;
    /** 下线时间，NULL 表示当前有效 */
    private Date offlineTime;
    /** 创建人 */
    private String createBy;
    /** 创建时间 */
    private Date createTime;

    public Long getPublishId() { return publishId; }
    public void setPublishId(Long publishId) { this.publishId = publishId; }
    public Long getLayerId() { return layerId; }
    public void setLayerId(Long layerId) { this.layerId = layerId; }
    public String getServiceType() { return serviceType; }
    public void setServiceType(String serviceType) { this.serviceType = serviceType; }
    public String getServiceUrl() { return serviceUrl; }
    public void setServiceUrl(String serviceUrl) { this.serviceUrl = serviceUrl; }
    public Integer getSrid() { return srid; }
    public void setSrid(Integer srid) { this.srid = srid; }
    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }
    public String getPublishStatus() { return publishStatus; }
    public void setPublishStatus(String publishStatus) { this.publishStatus = publishStatus; }
    public Date getPublishTime() { return publishTime; }
    public void setPublishTime(Date publishTime) { this.publishTime = publishTime; }
    public Date getOfflineTime() { return offlineTime; }
    public void setOfflineTime(Date offlineTime) { this.offlineTime = offlineTime; }
    public String getCreateBy() { return createBy; }
    public void setCreateBy(String createBy) { this.createBy = createBy; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
}
