package com.ruoyi.gis.domain;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.util.Date;

/**
 * 数据资产实体（对应表 gis_data_asset）。
 *
 * <p>依据：详细设计 §5.4.1。上传的原始文件登记于此，
 * 后续解析/转换任务通过 assetId 关联。</p>
 *
 * @author 项目实施组
 */
public class GisDataAsset {

    private Long assetId;
    private String assetName;
    private String assetType;
    private String storagePath;
    private Long fileSize;
    private String fileMd5;
    private Integer originSrid;
    private String metaJson;
    private String uploadBy;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date uploadTime;
    /** 0 已上传 / 1 已处理 / 2 处理失败 */
    private String status;
    private String delFlag;

    public Long getAssetId() { return assetId; }
    public void setAssetId(Long assetId) { this.assetId = assetId; }
    public String getAssetName() { return assetName; }
    public void setAssetName(String assetName) { this.assetName = assetName; }
    public String getAssetType() { return assetType; }
    public void setAssetType(String assetType) { this.assetType = assetType; }
    public String getStoragePath() { return storagePath; }
    public void setStoragePath(String storagePath) { this.storagePath = storagePath; }
    public Long getFileSize() { return fileSize; }
    public void setFileSize(Long fileSize) { this.fileSize = fileSize; }
    public String getFileMd5() { return fileMd5; }
    public void setFileMd5(String fileMd5) { this.fileMd5 = fileMd5; }
    public Integer getOriginSrid() { return originSrid; }
    public void setOriginSrid(Integer originSrid) { this.originSrid = originSrid; }
    public String getMetaJson() { return metaJson; }
    public void setMetaJson(String metaJson) { this.metaJson = metaJson; }
    public String getUploadBy() { return uploadBy; }
    public void setUploadBy(String uploadBy) { this.uploadBy = uploadBy; }
    public Date getUploadTime() { return uploadTime; }
    public void setUploadTime(Date uploadTime) { this.uploadTime = uploadTime; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
}
