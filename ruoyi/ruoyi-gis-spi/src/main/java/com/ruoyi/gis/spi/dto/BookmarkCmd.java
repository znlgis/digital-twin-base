package com.ruoyi.gis.spi.dto;

/**
 * 书签保存入参（SPI-06 IBookmarkSpi#save）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class BookmarkCmd {

    /** 书签名称 */
    private final String bookmarkName;
    /** 视图状态 JSON（中心点、级别、底图、图层显隐） */
    private final String viewJson;
    /** 缩略图（base64 或相对路径） */
    private final String thumbnail;
    /** 归属用户 ID */
    private final Long ownerId;

    public BookmarkCmd(String bookmarkName, String viewJson, String thumbnail, Long ownerId) {
        if (bookmarkName == null || bookmarkName.isEmpty()) { throw new IllegalArgumentException("bookmarkName 不能为空"); }
        if (viewJson == null || viewJson.isEmpty()) { throw new IllegalArgumentException("viewJson 不能为空"); }
        this.bookmarkName = bookmarkName;
        this.viewJson = viewJson;
        this.thumbnail = thumbnail;
        this.ownerId = ownerId;
    }

    public String getBookmarkName() { return bookmarkName; }
    public String getViewJson() { return viewJson; }
    public String getThumbnail() { return thumbnail; }
    public Long getOwnerId() { return ownerId; }
}
