package com.ruoyi.gis.spi.dto;

/**
 * 资产上传入参（SPI-05 IAssetSpi#upload）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class AssetUploadCmd {

    /** 文件名 */
    private final String fileName;
    /** MIME 类型 */
    private final String contentType;
    /** 文件内容 */
    private final byte[] content;
    /** 业务标记，如 emg-icon */
    private final String bizTag;

    public AssetUploadCmd(String fileName, String contentType, byte[] content, String bizTag) {
        if (fileName == null || fileName.isEmpty()) { throw new IllegalArgumentException("fileName 不能为空"); }
        if (content == null) { throw new IllegalArgumentException("content 不能为空"); }
        this.fileName = fileName;
        this.contentType = contentType;
        this.content = content;
        this.bizTag = bizTag;
    }

    public String getFileName() { return fileName; }
    public String getContentType() { return contentType; }
    public byte[] getContent() { return content; }
    public String getBizTag() { return bizTag; }
}
