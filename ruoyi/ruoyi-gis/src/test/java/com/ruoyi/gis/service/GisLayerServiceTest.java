package com.ruoyi.gis.service;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisLayerCatalog;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 图层目录树拼装验证（API-101）。
 *
 * <p>§6.5 要求"目录树接口一次返回全量树并在内存拼装，避免前端逐层请求"，
 * 因此拼装逻辑的正确性（父子关系、排序、无父节点归为根）必须可测。</p>
 *
 * <p>本类用 Mockito 隔离 Mapper，只验证拼装与校验逻辑，不依赖数据库。</p>
 *
 * @author 项目实施组
 */
class GisLayerServiceTest {

    private GisLayerCatalog node(long id, Long parentId, String name, int sort) {
        GisLayerCatalog c = new GisLayerCatalog();
        c.setCatalogId(id);
        c.setParentId(parentId);
        c.setCatalogName(name);
        c.setSortOrder(sort);
        c.setStatus("0");
        return c;
    }

    private GisLayerService serviceWith(List<GisLayerCatalog> catalogs) {
        com.ruoyi.gis.mapper.GisLayerMapper mapper =
                org.mockito.Mockito.mock(com.ruoyi.gis.mapper.GisLayerMapper.class);
        when(mapper.selectCatalogList()).thenReturn(catalogs);
        return new GisLayerService(mapper, permissionEvaluator());
    }

    /**
     * 构造权限判定器（本类测试不涉及权限过滤，用默认拒绝的空实现即可）。
     *
     * @return 判定器
     */
    private com.ruoyi.gis.permission.LayerPermissionEvaluator permissionEvaluator() {
        return new com.ruoyi.gis.permission.LayerPermissionEvaluator(
                org.mockito.Mockito.mock(com.ruoyi.gis.mapper.GisLayerPermissionMapper.class));
    }

    @Test
    @DisplayName("P111-1 目录树：父子关系正确拼装")
    void buildsTreeHierarchy() {
        List<GisLayerCatalog> all = List.of(
                node(1, 0L, "根目录A", 1),
                node(2, 1L, "子目录A1", 1),
                node(3, 2L, "孙目录A1a", 1),
                node(4, 0L, "根目录B", 2));
        List<GisLayerCatalog> roots = serviceWith(all).selectCatalogTree();

        assertThat(roots).hasSize(2);
        assertThat(roots.get(0).getCatalogName()).isEqualTo("根目录A");
        assertThat(roots.get(0).getChildren()).hasSize(1);
        assertThat(roots.get(0).getChildren().get(0).getCatalogName()).isEqualTo("子目录A1");
        assertThat(roots.get(0).getChildren().get(0).getChildren())
                .as("应支持多级嵌套").hasSize(1);
    }

    @Test
    @DisplayName("P111-2 目录树：按 sortOrder 排序")
    void sortsBySortOrder() {
        List<GisLayerCatalog> all = List.of(
                node(1, 0L, "后", 20),
                node(2, 0L, "前", 5),
                node(3, 0L, "中", 10));
        List<GisLayerCatalog> roots = serviceWith(all).selectCatalogTree();
        assertThat(roots).extracting(GisLayerCatalog::getCatalogName)
                .containsExactly("前", "中", "后");
    }

    @Test
    @DisplayName("P111-3 目录树：父节点缺失时归为根（避免数据不一致导致节点丢失）")
    void orphanBecomesRoot() {
        List<GisLayerCatalog> all = List.of(
                node(1, 0L, "正常根", 1),
                node(2, 999L, "孤儿节点", 2));
        List<GisLayerCatalog> roots = serviceWith(all).selectCatalogTree();
        assertThat(roots).hasSize(2);
        assertThat(roots).extracting(GisLayerCatalog::getCatalogName)
                .contains("孤儿节点");
    }

    @Test
    @DisplayName("P111-4 新增目录：名称或编码为空 → 1004")
    void insertCatalogValidatesRequired() {
        GisLayerService svc = serviceWith(List.of());
        GisLayerCatalog noName = new GisLayerCatalog();
        noName.setCatalogCode("x");
        assertThatThrownBy(() -> svc.insertCatalog(noName))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_MISSING));
    }

    @Test
    @DisplayName("P111-5 删除目录：目录下有图层时拒绝（§5.2 目录删除前必须迁走图层）")
    void deleteCatalogRejectsWhenHasLayers() {
        com.ruoyi.gis.mapper.GisLayerMapper mapper =
                org.mockito.Mockito.mock(com.ruoyi.gis.mapper.GisLayerMapper.class);
        when(mapper.countLayerByCatalog(any())).thenReturn(3);
        GisLayerService svc = new GisLayerService(mapper, permissionEvaluator());
        assertThatThrownBy(() -> svc.deleteCatalog(1L))
                .isInstanceOf(GisBizException.class)
                .hasMessageContaining("3 个图层");
    }

    @Test
    @DisplayName("P113-1 图层排序：正常数组下发给 Mapper")
    void updateLayerSortOK() {
        com.ruoyi.gis.mapper.GisLayerMapper mapper =
                org.mockito.Mockito.mock(com.ruoyi.gis.mapper.GisLayerMapper.class);
        when(mapper.updateLayerSort(any(Long[].class), any(Integer[].class))).thenReturn(3);
        GisLayerService service = new GisLayerService(mapper, permissionEvaluator());

        int rows = service.updateLayerSort(new Long[]{11L, 12L, 13L}, new Integer[]{0, 1, 2});

        assertThat(rows).isEqualTo(3);
        org.mockito.Mockito.verify(mapper).updateLayerSort(
                org.mockito.ArgumentMatchers.argThat(a -> a != null && a.length == 3 && a[0] == 11L),
                org.mockito.ArgumentMatchers.argThat(a -> a != null && a.length == 3 && a[2] == 2));
    }

    @Test
    @DisplayName("P113-2 图层排序：长度不一致必须拒绝")
    void updateLayerSortRejectsMismatch() {
        GisLayerService service = serviceWith(java.util.List.of());

        assertThatThrownBy(() -> service.updateLayerSort(new Long[]{1L, 2L}, new Integer[]{0}))
                .isInstanceOf(GisBizException.class)
                .hasMessageContaining("等长");
    }

    @Test
    @DisplayName("P113-3 图层排序：空数组与负排序值必须拒绝")
    void updateLayerSortRejectsInvalid() {
        GisLayerService service = serviceWith(java.util.List.of());

        assertThatThrownBy(() -> service.updateLayerSort(new Long[0], new Integer[0]))
                .isInstanceOf(GisBizException.class);
        assertThatThrownBy(() -> service.updateLayerSort(new Long[]{1L}, new Integer[]{-1}))
                .isInstanceOf(GisBizException.class)
                .hasMessageContaining("非负");
    }

    @Test
    @DisplayName("P113-4 目录排序：正常下发与校验")
    void updateCatalogSortOK() {
        com.ruoyi.gis.mapper.GisLayerMapper mapper =
                org.mockito.Mockito.mock(com.ruoyi.gis.mapper.GisLayerMapper.class);
        when(mapper.updateCatalogSort(any(Long[].class), any(Integer[].class))).thenReturn(2);
        GisLayerService service = new GisLayerService(mapper, permissionEvaluator());

        assertThat(service.updateCatalogSort(new Long[]{5L, 6L}, new Integer[]{1, 0})).isEqualTo(2);
        assertThatThrownBy(() -> service.updateCatalogSort(new Long[]{5L}, new Integer[]{1, 2}))
                .isInstanceOf(GisBizException.class);
    }

    @Test
    @DisplayName("P115-1 新增图层未指定目录：自动挂到默认目录（避免落「未分类」）")
    void insertLayerUsesDefaultCatalog() {
        com.ruoyi.gis.mapper.GisLayerMapper mapper =
                org.mockito.Mockito.mock(com.ruoyi.gis.mapper.GisLayerMapper.class);
        GisLayerCatalog def = node(99, 0L, "默认目录", 0);
        def.setCatalogCode("default");
        when(mapper.selectCatalogByCode("default")).thenReturn(def);
        GisLayerService service = new GisLayerService(mapper, permissionEvaluator());

        com.ruoyi.gis.domain.GisLayer layer = new com.ruoyi.gis.domain.GisLayer();
        layer.setLayerName("演示倾斜摄影");
        layer.setLayerCode("demo_osgb");
        layer.setLayerType("OSGB");
        service.insertLayer(layer);

        assertThat(layer.getCatalogId()).as("应自动挂到默认目录").isEqualTo(99L);
        org.mockito.Mockito.verify(mapper).insertLayer(layer);
    }

    @Test
    @DisplayName("P115-2 默认目录不存在时自动创建，再挂图层")
    void insertLayerCreatesDefaultCatalogWhenMissing() {
        com.ruoyi.gis.mapper.GisLayerMapper mapper =
                org.mockito.Mockito.mock(com.ruoyi.gis.mapper.GisLayerMapper.class);
        when(mapper.selectCatalogByCode("default")).thenReturn(null);
        org.mockito.Mockito.doAnswer(inv -> {
            GisLayerCatalog c = inv.getArgument(0);
            c.setCatalogId(77L);
            return 1;
        }).when(mapper).insertCatalog(org.mockito.ArgumentMatchers.any(GisLayerCatalog.class));
        GisLayerService service = new GisLayerService(mapper, permissionEvaluator());

        com.ruoyi.gis.domain.GisLayer layer = new com.ruoyi.gis.domain.GisLayer();
        layer.setLayerName("BIM 模型");
        layer.setLayerCode("demo_bim");
        layer.setLayerType("BIM");
        service.insertLayer(layer);

        assertThat(layer.getCatalogId()).isEqualTo(77L);
        org.mockito.Mockito.verify(mapper).insertCatalog(org.mockito.ArgumentMatchers.any(GisLayerCatalog.class));
    }

    @Test
    @DisplayName("P115-3 已指定目录的图层不被改写")
    void insertLayerKeepsExplicitCatalog() {
        com.ruoyi.gis.mapper.GisLayerMapper mapper =
                org.mockito.Mockito.mock(com.ruoyi.gis.mapper.GisLayerMapper.class);
        GisLayerService service = new GisLayerService(mapper, permissionEvaluator());

        com.ruoyi.gis.domain.GisLayer layer = new com.ruoyi.gis.domain.GisLayer();
        layer.setLayerName("测试POI");
        layer.setLayerCode("test_poi");
        layer.setCatalogId(1L);
        service.insertLayer(layer);

        assertThat(layer.getCatalogId()).isEqualTo(1L);
        org.mockito.Mockito.verify(mapper, org.mockito.Mockito.never()).insertCatalog(org.mockito.ArgumentMatchers.any());
    }
}