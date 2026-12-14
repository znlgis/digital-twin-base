package com.ruoyi.gis.spi.dto;

import java.util.List;
import java.util.Collections;

/**
 * 图层权限判定入参（SPI-10 IPermissionSpi）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class LayerPermissionQuery {

    /** 用户 ID */
    private final Long userId;
    /** 部门 ID */
    private final Long deptId;
    /** 待判定图层集合 */
    private final List<Long> layerIds;

    public LayerPermissionQuery(Long userId, Long deptId, List<Long> layerIds) {
        if (userId == null) { throw new IllegalArgumentException("userId 不能为空"); }
        this.userId = userId;
        this.deptId = deptId;
        this.layerIds = layerIds == null ? java.util.Collections.emptyList() : java.util.List.copyOf(layerIds);
    }

    public Long getUserId() { return userId; }
    public Long getDeptId() { return deptId; }
    public List<Long> getLayerIds() { return layerIds; }
}
