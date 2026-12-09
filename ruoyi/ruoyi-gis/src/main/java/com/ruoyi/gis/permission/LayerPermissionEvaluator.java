package com.ruoyi.gis.permission;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisLayer;
import com.ruoyi.gis.mapper.GisLayerPermissionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 图层权限判定器（详细设计 §6.5 权限判定）。
 *
 * <p>依据：§650「LayerPermissionEvaluator 组合图层权限、部门、公开标记三类规则，
 * 新增维度加一个规格」。</p>
 *
 * <h3>判定顺序（短路求值，命中即返回）</h3>
 * <ol>
 *   <li><b>管理员</b> → MANAGE（不做任何过滤，避免把自己锁在门外）</li>
 *   <li><b>显式授权</b> → 按 USER / ROLE / DEPT 三类主体取并集，取最高级别</li>
 *   <li><b>图层 is_public='1'</b> → READ</li>
 *   <li>以上都不命中 → <b>无权限</b>（默认拒绝，不是默认放行）</li>
 * </ol>
 *
 * <p><b>默认拒绝</b>是安全设计的核心：漏配权限时应"看不见"而不是"全可见"。</p>
 *
 * @author 项目实施组
 */
@Component
public class LayerPermissionEvaluator {

    private static final Logger log = LoggerFactory.getLogger(LayerPermissionEvaluator.class);

    /** 权限级别（数值越大权限越高） */
    public static final String READ = "READ";
    public static final String EDIT = "EDIT";
    public static final String MANAGE = "MANAGE";

    private final GisLayerPermissionMapper permissionMapper;

    public LayerPermissionEvaluator(GisLayerPermissionMapper permissionMapper) {
        this.permissionMapper = permissionMapper;
    }

    /**
     * 判定用户对图层的权限级别。
     *
     * @param layer   图层
     * @param userId  用户 ID
     * @param roleIds 角色 ID 列表
     * @param deptId  部门 ID
     * @param isAdmin 是否管理员
     * @return 权限级别；null 表示无权限
     */
    @DataSource(DataSourceType.SLAVE)
    public String evaluate(GisLayer layer, Long userId, List<Long> roleIds, Long deptId, boolean isAdmin) {
        if (layer == null) {
            return null;
        }
        // 1) 管理员直接放行
        if (isAdmin) {
            return MANAGE;
        }
        // 2) 显式授权（三类主体并集，取最高）
        String granted = permissionMapper.selectMaxPermLevel(layer.getLayerId(), userId, roleIds, deptId);
        if (granted != null) {
            return granted;
        }
        // 3) 公开图层 → READ
        if ("1".equals(layer.getIsPublic())) {
            return READ;
        }
        // 4) 默认拒绝
        return null;
    }

    /**
     * 判断是否达到指定权限级别。
     *
     * @param actual   实际级别
     * @param required 要求级别
     * @return true 表示满足
     */
    public boolean meets(String actual, String required) {
        return rank(actual) >= rank(required);
    }

    /**
     * 校验权限，不满足抛 3003（无图层编辑权限，§14.1）。
     *
     * @param layer    图层
     * @param userId   用户 ID
     * @param roleIds  角色 ID
     * @param deptId   部门 ID
     * @param isAdmin  是否管理员
     * @param required 要求级别
     * @param action   动作描述（用于错误提示）
     */
    @DataSource(DataSourceType.SLAVE)
    public void assertPermitted(GisLayer layer, Long userId, List<Long> roleIds, Long deptId,
                                boolean isAdmin, String required, String action) {
        String actual = evaluate(layer, userId, roleIds, deptId, isAdmin);
        if (!meets(actual, required)) {
            log.warn("权限拒绝：user={} layer={} 需要 {} 实际 {}", userId,
                    layer == null ? null : layer.getLayerId(), required, actual);
            throw new GisBizException(GisErrorCode.RESOURCE_FORBIDDEN,
                    "无权" + action + "该图层");
        }
    }

    /**
     * 权限级别转数值。
     *
     * @param level 级别
     * @return 数值（MANAGE=3 / EDIT=2 / READ=1 / null=0）
     */
    public int rank(String level) {
        if (level == null) return 0;
        switch (level) {
            case MANAGE: return 3;
            case EDIT: return 2;
            case READ: return 1;
            default: return 0;
        }
    }
}
