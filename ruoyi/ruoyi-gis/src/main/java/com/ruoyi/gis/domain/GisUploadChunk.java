package com.ruoyi.gis.domain;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.util.Date;

/**
 * 分片上传会话实体（对应表 gis_upload_chunk）。
 *
 * <p>依据：详细设计 §5.4.2 与 §6.6 状态机。</p>
 *
 * <h3>状态流转</h3>
 * <pre>
 *   INIT ──首片上传──> UPLOADING ──合并──> MERGING ──校验通过──> DONE
 *                        │                  │
 *                        │                  └──MD5 不符/缺片──> FAILED
 *                        └──超时──> EXPIRED
 * </pre>
 *
 * <p>{@code chunkBitmap} 记录已完成分片索引（如 "1110011"），
 * 用于断点续传与合并前完整性校验。</p>
 *
 * @author 项目实施组
 */
public class GisUploadChunk {

    private String uploadId;
    private String fileName;
    private Long fileSize;
    private Integer chunkSize;
    private Integer chunkTotal;
    private Integer chunkDone;
    /** 已完成分片位图，如 "1110011" */
    private String chunkBitmap;
    private String fileMd5;
    private String storagePath;
    /** INIT / UPLOADING / MERGING / DONE / FAILED / EXPIRED */
    private String status;
    private String createBy;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createTime;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date updateTime;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date expireTime;

    public String getUploadId() { return uploadId; }
    public void setUploadId(String uploadId) { this.uploadId = uploadId; }
    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public Long getFileSize() { return fileSize; }
    public void setFileSize(Long fileSize) { this.fileSize = fileSize; }
    public Integer getChunkSize() { return chunkSize; }
    public void setChunkSize(Integer chunkSize) { this.chunkSize = chunkSize; }
    public Integer getChunkTotal() { return chunkTotal; }
    public void setChunkTotal(Integer chunkTotal) { this.chunkTotal = chunkTotal; }
    public Integer getChunkDone() { return chunkDone; }
    public void setChunkDone(Integer chunkDone) { this.chunkDone = chunkDone; }
    public String getChunkBitmap() { return chunkBitmap; }
    public void setChunkBitmap(String chunkBitmap) { this.chunkBitmap = chunkBitmap; }
    public String getFileMd5() { return fileMd5; }
    public void setFileMd5(String fileMd5) { this.fileMd5 = fileMd5; }
    public String getStoragePath() { return storagePath; }
    public void setStoragePath(String storagePath) { this.storagePath = storagePath; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getCreateBy() { return createBy; }
    public void setCreateBy(String createBy) { this.createBy = createBy; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
    public Date getUpdateTime() { return updateTime; }
    public void setUpdateTime(Date updateTime) { this.updateTime = updateTime; }
    public Date getExpireTime() { return expireTime; }
    public void setExpireTime(Date expireTime) { this.expireTime = expireTime; }
}
