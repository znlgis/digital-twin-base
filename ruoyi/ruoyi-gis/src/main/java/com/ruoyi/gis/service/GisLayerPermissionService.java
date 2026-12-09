package com.ruoyi.gis.service;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisLayer;
import com.ruoyi.gis.domain.GisLayerPermission;
import com.ruoyi.gis.mapper.GisLayerMapper;
import com.ruoyi.gis.mapper.GisLayerPermissionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/**
 * 图层权限服务。
 *
 * @author 项目实施组
 */
@Service
public class GisLayerPermissionService {

    /** 合法授权对象类型 */
    private static final Set<String> SUBJECT_TYPES = Set.of("USER", "ROLE", "DEPT");
    /** 合法权限级别 */
    private static final Set<String> PERM_LEVELS = Set.of("READ", "EDIT", "MANAGE");

    private final GisLayerPermissionMapper permissionMapper;
    private final GisLayerMapper layerMapper;

    public GisLayerPermissionService(GisLayerPermissionMapper permissionMapper,
                                     GisLayerMapper layerMapper) {
        this.permissionMapper = permissionMapper;
        this.layerMapper = layerMapper;
    }

    /**
     * 查询图层的授权列表。
     *
     * @param layerId 图层 ID
     * @return 授权列表
     */
    @DataSource(DataSourceType.SLAVE)
    public List<GisLayerPermission> listByLayer(Long layerId) {
        return permissionMapper.selectByLayer(layerId);
    }

    /**
     * 新增/覆盖授权。
     *
     * <p>同一 (layer_id, subject_type, subject_id) 唯一，重复提交走 upsert
     * 更新权限级别（§5.3.6 唯一索引 uk_layer_perm）。</p>
     *
     * @param perm     授权
     * @param createBy 操作人
     * @return 授权 ID
     */
    @DataSource(DataSourceType.SLAVE)
    @Transactional(rollbackFor = Exception.class)
    public Long grant(GisLayerPermission perm, String createBy) {
        if (perm.getLayerId() == null) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "layerId 不能为空");
        }
        if (perm.getSubjectType() == null || !SUBJECT_TYPES.contains(perm.getSubjectType())) {
            throw new GisBizException(GisErrorCode.ENUM_INVALID,
                    "subjectType 只能为 USER / ROLE / DEPT");
        }
        if (perm.getSubjectId() == null) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "subjectId 不能为空");
        }
        if (perm.getPermLevel() == null || !PERM_LEVELS.contains(perm.getPermLevel())) {
            throw new GisBizException(GisErrorCode.ENUM_INVALID,
                    "permLevel 只能为 READ / EDIT / MANAGE");
        }
        GisLayer layer = layerMapper.selectLayerById(perm.getLayerId());
        if (layer == null) {
            throw new GisBizException(GisErrorCode.LAYER_NOT_FOUND, "图层不存在");
        }
        perm.setCreateBy(createBy);
        permissionMapper.insertPermission(perm);
        return perm.getPermId();
    }

    /**
     * 撤销授权。
     *
     * @param permId 授权 ID
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    public int revoke(Long permId) {
        return permissionMapper.deletePermission(permId);
    }
}
