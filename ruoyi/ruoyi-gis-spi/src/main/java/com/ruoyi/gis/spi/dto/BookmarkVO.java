package com.ruoyi.gis.spi.dto;

/**
 * 书签出参（SPI-06 出参）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class BookmarkVO {

    /** 书签 ID */
    private final Long bookmarkId;
    /** 名称 */
    private final String bookmarkName;
    /** 视图状态 JSON */
    private final String viewJson;
    /** 缩略图 */
    private final String thumbnail;
    /** 归属用户 ID */
    private final Long ownerId;

    public BookmarkVO(Long bookmarkId, String bookmarkName, String viewJson, String thumbnail, Long ownerId) {
        if (bookmarkId == null) { throw new IllegalArgumentException("bookmarkId 不能为空"); }
        if (bookmarkName == null || bookmarkName.isEmpty()) { throw new IllegalArgumentException("bookmarkName 不能为空"); }
        if (viewJson == null || viewJson.isEmpty()) { throw new IllegalArgumentException("viewJson 不能为空"); }
        this.bookmarkId = bookmarkId;
        this.bookmarkName = bookmarkName;
        this.viewJson = viewJson;
        this.thumbnail = thumbnail;
        this.ownerId = ownerId;
    }

    public Long getBookmarkId() { return bookmarkId; }
    public String getBookmarkName() { return bookmarkName; }
    public String getViewJson() { return viewJson; }
    public String getThumbnail() { return thumbnail; }
    public Long getOwnerId() { return ownerId; }
}
