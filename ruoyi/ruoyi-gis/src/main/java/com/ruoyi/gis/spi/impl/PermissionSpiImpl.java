package com.ruoyi.gis.spi.impl;

import com.ruoyi.gis.domain.GisLayer;
import com.ruoyi.gis.mapper.GisLayerPermissionMapper;
import com.ruoyi.gis.permission.LayerPermissionEvaluator;
import com.ruoyi.gis.service.GisLayerService;
import com.ruoyi.gis.spi.IPermissionSpi;
import com.ruoyi.gis.spi.dto.LayerPermissionQuery;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * SPI-10 图层数据权限契约实现。
 *
 * <p>委托 {@link LayerPermissionEvaluator}，与 REST 侧的图层权限判定走同一张
 * {@code gis_layer_permission} 表与同一套等级比较，避免“接口能看、SPI 说不能看”。</p>
 *
 * <p><b>权限模型边界</b>：SPI 只判平台侧的角色/部门授予，业务侧的房间成员权限
 * 在其之上叠加；任一层拒绝即拒绝（V1.2 §9.10）。</p>
 *
 * @author 项目实施组
 */
@Service
public class PermissionSpiImpl implements IPermissionSpi {

    /** 需要的最小读取等级 */
    private static final String READ = "READ";
    /** 需要的最小写入等级 */
    private static final String WRITE = "WRITE";

    private final GisLayerService layerService;
    private final LayerPermissionEvaluator evaluator;
    private final GisLayerPermissionMapper permissionMapper;

    public PermissionSpiImpl(GisLayerService layerService, LayerPermissionEvaluator evaluator,
                             GisLayerPermissionMapper permissionMapper) {
        this.layerService = layerService;
        this.evaluator = evaluator;
        this.permissionMapper = permissionMapper;
    }

    @Override
    public Boolean canRead(Long userId, Long layerId) {
        return check(userId, layerId, READ);
    }

    @Override
    public Boolean canWrite(Long userId, Long layerId) {
        return check(userId, layerId, WRITE);
    }

    @Override
    public List<Long> filterLayerIds(LayerPermissionQuery query) {
        if (query.getLayerIds() == null || query.getLayerIds().isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> allowed = new ArrayList<>();
        for (Long layerId : query.getLayerIds()) {
            if (Boolean.TRUE.equals(canRead(query.getUserId(), layerId))) {
                allowed.add(layerId);
            }
        }
        return allowed;
    }

    /**
     * 判定某等级。
     *
     * <p>公开图层对所有已登录用户可读；非公开图层按授权表判定。</p>
     *
     * @param userId   用户 ID
     * @param layerId  图层 ID
     * @param required 需要的最小等级
     * @return 是否允许
     */
    private Boolean check(Long userId, Long layerId, String required) {
        if (layerId == null) {
            return Boolean.FALSE;
        }
        GisLayer layer = SpiExceptionMapper.call(() -> layerService.selectLayerById(layerId));
        if (layer == null) {
            return Boolean.FALSE;
        }
        // 公开且启用：登录即可读；写仍然要走授权
        boolean isPublic = "1".equals(layer.getIsPublic()) && "0".equals(layer.getStatus());
        if (isPublic && READ.equals(required)) {
            return Boolean.TRUE;
        }
        String level = SpiExceptionMapper.call(
                () -> evaluator.evaluate(layer, userId, Collections.emptyList(), null, Boolean.FALSE));
        return evaluator.meets(level, required);
    }
}
