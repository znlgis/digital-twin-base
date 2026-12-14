package com.ruoyi.emg.domain.entity;

import java.time.OffsetDateTime;

/**
 * 图标分类树实体（emg_icon_catalog）。
 *  *
 *  * <p>依据：V1.0 §5.6 代码 5-4 与业务方案表 6-9。parent_id 自关联，层级不超过三级
 *  * （服务层在插入/改名时校验）。status 与 scope 同表：停用分类不出现在选择面板，
 *  * 但已落图的图标仍能按 category_id 反查名称。
 *
 * @author 项目实施组
 */
public class EmgIconCatalog {

    /** 分类主键 */
    private Long categoryId;
    /** 上级分类 ID，空为一级 */
    private Long parentId;
    /** 分类名称 */
    private String categoryName;
    /** 分类编码，全局唯一 */
    private String categoryCode;
    /** 同级排序号 */
    private Integer sortNo;
    /** 作用域 SYSTEM/PERSONAL */
    private String scope;
    /** 个性分类属主 */
    private Long ownerId;
    /** 状态 ON/OFF */
    private String status;
    /** 创建时间 */
    private OffsetDateTime createTime;

    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }
    public Long getParentId() { return parentId; }
    public void setParentId(Long parentId) { this.parentId = parentId; }
    public String getCategoryName() { return categoryName; }
    public void setCategoryName(String categoryName) { this.categoryName = categoryName; }
    public String getCategoryCode() { return categoryCode; }
    public void setCategoryCode(String categoryCode) { this.categoryCode = categoryCode; }
    public Integer getSortNo() { return sortNo; }
    public void setSortNo(Integer sortNo) { this.sortNo = sortNo; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public Long getOwnerId() { return ownerId; }
    public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getCreateTime() { return createTime; }
    public void setCreateTime(OffsetDateTime createTime) { this.createTime = createTime; }
}
