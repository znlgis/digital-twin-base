package com.ruoyi.gis.service;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisLayer;
import com.ruoyi.gis.domain.GisLayerCatalog;
import com.ruoyi.gis.mapper.GisLayerMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 图层的目录服务（API-101 ~ API-113）。
 *
 * <p>依据：详细设计 §6.5（图层与目录接口）。GIS 业务表在 PostgreSQL，
 * 所有方法标注 {@code @DataSource(SLAVE)}。</p>
 *
 * <h3>目录树拼装</h3>
 * 一次查全量目录，在内存按 {@code parent_id} 组装树（§6.5：避免前端逐层请求）。
 *
 * @author 项目实施组
 */
@Service
public class GisLayerService {

    /** 「默认目录」的固定编码：图层未指定目录时自动挂到它名下（见 resolveDefaultCatalogId） */
    static final String DEFAULT_CATALOG_CODE = "default";

    private final GisLayerMapper layerMapper;
    /** 图层权限判定器（§6.5）：列表查询必须按权限过滤 */
    private final com.ruoyi.gis.permission.LayerPermissionEvaluator permissionEvaluator;

    public GisLayerService(GisLayerMapper layerMapper,
                           com.ruoyi.gis.permission.LayerPermissionEvaluator permissionEvaluator) {
        this.layerMapper = layerMapper;
        this.permissionEvaluator = permissionEvaluator;
    }

    /**
     * 查询目录树（API-101）。
     *
     * @return 树形目录（根节点列表）
     */
    @DataSource(DataSourceType.SLAVE)
    public List<GisLayerCatalog> selectCatalogTree() {
        List<GisLayerCatalog> all = layerMapper.selectCatalogList();
        Map<Long, GisLayerCatalog> index = new LinkedHashMap<>();
        for (GisLayerCatalog c : all) {
            index.put(c.getCatalogId(), c);
        }
        List<GisLayerCatalog> roots = new ArrayList<>();
        for (GisLayerCatalog c : all) {
            Long parentId = c.getParentId();
            if (parentId == null || parentId == 0L || !index.containsKey(parentId)) {
                roots.add(c);
            } else {
                index.get(parentId).getChildren().add(c);
            }
        }
        sortRecursively(roots);
        return roots;
    }

    /**
     * 递归排序（按 sortOrder，其次 ID）。
     *
     * @param nodes 节点列表
     */
    private void sortRecursively(List<GisLayerCatalog> nodes) {
        nodes.sort(Comparator.comparing(
                (GisLayerCatalog c) -> c.getSortOrder() == null ? 0 : c.getSortOrder())
                .thenComparing(GisLayerCatalog::getCatalogId));
        for (GisLayerCatalog node : nodes) {
            if (!node.getChildren().isEmpty()) {
                sortRecursively(node.getChildren());
            }
        }
    }

    /**
     * 新增目录（API-102）。
     *
     * @param catalog 目录
     * @return 目录 ID
     */
    @DataSource(DataSourceType.SLAVE)
    @Transactional(rollbackFor = Exception.class)
    public Long insertCatalog(GisLayerCatalog catalog) {
        if (catalog.getCatalogName() == null || catalog.getCatalogName().isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "目录名称不能为空");
        }
        if (catalog.getCatalogCode() == null || catalog.getCatalogCode().isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "目录编码不能为空");
        }
        if (catalog.getParentId() == null) {
            catalog.setParentId(0L);
        }
        layerMapper.insertCatalog(catalog);
        return catalog.getCatalogId();
    }

    /**
     * 修改目录（API-103）。
     *
     * @param catalog 目录
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    public int updateCatalog(GisLayerCatalog catalog) {
        if (catalog.getCatalogId() == null) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "catalogId 不能为空");
        }
        return layerMapper.updateCatalog(catalog);
    }

    /**
     * 删除目录（API-104）。
     *
     * <p>目录下仍有图层时拒绝删除（§5.2：目录删除前必须迁走图层）。</p>
     *
     * @param catalogId 目录 ID
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    public int deleteCatalog(Long catalogId) {
        int count = layerMapper.countLayerByCatalog(catalogId);
        if (count > 0) {
            throw new GisBizException(GisErrorCode.LAYER_DUPLICATE,
                    "目录下仍有 " + count + " 个图层，请先迁移后再删除");
        }
        return layerMapper.deleteCatalogById(catalogId);
    }

    /**
     * 查询图层列表（API-105）。
     *
     * @param catalogId 目录 ID（可选）
     * @param layerName 名称（可选，模糊）
     * @param layerType 类型（可选）
     * @param status    状态（可选）
     * @return 图层列表
     */
    @DataSource(DataSourceType.SLAVE)
    public List<GisLayer> selectLayerList(Long catalogId, String layerName, String layerType, String status) {
        return layerMapper.selectLayerList(catalogId, layerName, layerType, status);
    }

    /**
     * 按当前用户权限过滤的图层列表（§6.5 权限过滤）。
     *
     * <p><b>权限过滤必须在服务端完成</b>：前端裁剪只是显示层，</p>
     * <p>直接调 API 仍能拿到数据，等于没有权限控制（§7.3.2 明确"前端不二次裁剪"）。</p>
     *
     * <p>过滤规则：逐层调 {@link com.ruoyi.gis.permission.LayerPermissionEvaluator#evaluate}，
     * 无权限（返回 null，即默认拒绝）的图层不进入结果集。</p>
     *
     * @param catalogId 目录 ID（可选）
     * @param layerName 名称（可选）
     * @param layerType 类型（可选）
     * @param status    状态（可选）
     * @param userId    当前用户
     * @param roleIds   角色 ID 列表
     * @param deptId    部门 ID
     * @param isAdmin   是否管理员（管理员不过滤）
     * @return 有权访问的图层列表
     */
    @DataSource(DataSourceType.SLAVE)
    public List<GisLayer> selectLayerListFiltered(Long catalogId, String layerName, String layerType,
                                                  String status, Long userId, List<Long> roleIds,
                                                  Long deptId, boolean isAdmin) {
        List<GisLayer> all = layerMapper.selectLayerList(catalogId, layerName, layerType, status);
        if (isAdmin) {
            return all;
        }
        List<GisLayer> visible = new ArrayList<>();
        for (GisLayer l : all) {
            if (permissionEvaluator.evaluate(l, userId, roleIds, deptId, false) != null) {
                visible.add(l);
            }
        }
        return visible;
    }

    /**
     * 批量更新图层排序（管理端拖拽排序）。
     *
     * <p>校验：两个数组等长、非空、下标非负。不校验「是否同一目录」——
     * 管理端 UI 已限制同目录内拖拽，且跨目录拖拽本身也是一种合法的归类调整。</p>
     *
     * @param layerIds   图层 ID 数组
     * @param sortOrders 排序值数组
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    @Transactional(rollbackFor = Exception.class)
    public int updateLayerSort(Long[] layerIds, Integer[] sortOrders) {
        if (layerIds == null || sortOrders == null || layerIds.length == 0
                || layerIds.length != sortOrders.length) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "layerIds 与 sortOrders 必须等长且非空");
        }
        for (Integer order : sortOrders) {
            if (order == null || order < 0) {
                throw new GisBizException(GisErrorCode.PARAM_MISSING, "排序值必须为非负整数");
            }
        }
        return layerMapper.updateLayerSort(layerIds, sortOrders);
    }

    /**
     * 批量更新目录排序（管理端拖拽排序）。
     *
     * @param catalogIds 目录 ID 数组
     * @param sortOrders 排序值数组
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    @Transactional(rollbackFor = Exception.class)
    public int updateCatalogSort(Long[] catalogIds, Integer[] sortOrders) {
        if (catalogIds == null || sortOrders == null || catalogIds.length == 0
                || catalogIds.length != sortOrders.length) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "catalogIds 与 sortOrders 必须等长且非空");
        }
        for (Integer order : sortOrders) {
            if (order == null || order < 0) {
                throw new GisBizException(GisErrorCode.PARAM_MISSING, "排序值必须为非负整数");
            }
        }
        return layerMapper.updateCatalogSort(catalogIds, sortOrders);
    }

    /**
     * 查询图层详情（API-106）。
     *
     * @param layerId 图层 ID
     * @return 图层
     */
    @DataSource(DataSourceType.SLAVE)
    public GisLayer selectLayerById(Long layerId) {
        GisLayer layer = layerMapper.selectLayerById(layerId);
        if (layer == null) {
            throw new GisBizException(GisErrorCode.LAYER_NOT_FOUND, "图层不存在或已停用");
        }
        return layer;
    }

    /**
     * 查询图层的有效服务地址（前端加载用）。
     *
     * @param layerId 图层 ID
     * @return 服务地址列表
     */
    @DataSource(DataSourceType.SLAVE)
    public List<String> selectServiceUrls(Long layerId) {
        return layerMapper.selectActiveServiceUrls(layerId);
    }

    /**
     * 新增图层（API-107）。
     *
     * @param layer 图层
     * @return 图层 ID
     */
    @DataSource(DataSourceType.SLAVE)
    @Transactional(rollbackFor = Exception.class)
    public Long insertLayer(GisLayer layer) {
        if (layer.getLayerCode() == null || layer.getLayerCode().isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "图层编码不能为空");
        }
        if (layer.getLayerName() == null || layer.getLayerName().isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "图层名称不能为空");
        }
        GisLayer exists = layerMapper.selectLayerByCode(layer.getLayerCode());
        if (exists != null) {
            throw new GisBizException(GisErrorCode.LAYER_DUPLICATE,
                    "图层编码已存在：" + layer.getLayerCode());
        }
        // 目录兜底：三维数据导入（OSGB/BIM）常在脚本或开放接口里创建图层，
        // 不会带 catalogId；不兜底就会落进「未分类」，门户的目录分组形同虚设。
        // 这里统一挂到「默认目录」，没有就建一个——让「每个图层都有归属」成为不变量。
        if (layer.getCatalogId() == null) {
            layer.setCatalogId(resolveDefaultCatalogId(layer.getCreateBy()));
        }
        layerMapper.insertLayer(layer);
        return layer.getLayerId();
    }

    /**
     * 取「默认目录」ID，不存在则创建。
     *
     * <p>为什么用目录编码而不是名称：编码是稳定的键，管理员改目录名不会导致重复创建；
     * 名称只作为展示。目录编码固定为 {@code default}。</p>
     *
     * @param operator 操作人（创建目录时记录）
     * @return 默认目录 ID
     */
    @DataSource(DataSourceType.SLAVE)
    @Transactional(rollbackFor = Exception.class)
    public Long resolveDefaultCatalogId(String operator) {
        GisLayerCatalog existing = layerMapper.selectCatalogByCode(DEFAULT_CATALOG_CODE);
        if (existing != null) {
            return existing.getCatalogId();
        }
        GisLayerCatalog created = new GisLayerCatalog();
        created.setParentId(0L);
        created.setCatalogName("默认目录");
        created.setCatalogCode(DEFAULT_CATALOG_CODE);
        created.setSortOrder(0);
        created.setCreateBy(operator);
        layerMapper.insertCatalog(created);
        return created.getCatalogId();
    }

    /**
     * 修改图层（API-108）。
     *
     * @param layer 图层
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    public int updateLayer(GisLayer layer) {
        if (layer.getLayerId() == null) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "layerId 不能为空");
        }
        return layerMapper.updateLayer(layer);
    }

    /**
     * 逻辑删除图层（API-109）。
     *
     * @param layerId 图层 ID
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    public int deleteLayer(Long layerId) {
        return layerMapper.deleteLayerById(layerId);
    }

    /**
     * 启用/停用图层（API-112）。
     *
     * @param layerId 图层 ID
     * @param status  0 正常 / 1 停用
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    public int updateLayerStatus(Long layerId, String status) {
        if (!"0".equals(status) && !"1".equals(status)) {
            throw new GisBizException(GisErrorCode.ENUM_INVALID, "status 只能为 0（正常）或 1（停用）");
        }
        return layerMapper.updateLayerStatus(layerId, status);
    }
}
