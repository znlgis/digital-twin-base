package com.ruoyi.gis.spi.dto;

/**
 * 资产出参（SPI-05 / SPI-07 出参）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class AssetVO {

    /** 资产 ID */
    private final Long assetId;
    /** 文件名 */
    private final String fileName;
    /** 字节数 */
    private final Long fileSize;
    /** 访问地址（相对路径，不含绝对路径） */
    private final String url;
    /** MIME 类型 */
    private final String contentType;

    public AssetVO(Long assetId, String fileName, Long fileSize, String url, String contentType) {
        if (assetId == null) { throw new IllegalArgumentException("assetId 不能为空"); }
        if (fileName == null || fileName.isEmpty()) { throw new IllegalArgumentException("fileName 不能为空"); }
        this.assetId = assetId;
        this.fileName = fileName;
        this.fileSize = fileSize;
        this.url = url;
        this.contentType = contentType;
    }

    public Long getAssetId() { return assetId; }
    public String getFileName() { return fileName; }
    public Long getFileSize() { return fileSize; }
    public String getUrl() { return url; }
    public String getContentType() { return contentType; }
}
