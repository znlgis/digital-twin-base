package com.ruoyi.gis.service;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisBookmark;
import com.ruoyi.gis.domain.GisFeatureTemplate;
import com.ruoyi.gis.mapper.GisBookmarkMapper;
import com.ruoyi.gis.mapper.GisTemplateMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P3 交互面验证：属性模板版本化 + 书签数据权限。
 *
 * <p>关键约束（§6.9 / §6.10）：</p>
 * <ul>
 *   <li><b>模板变更必须新增版本</b>，不能原地改 field_defs——
 *       否则已绑定图层的历史要素属性会突然失效；</li>
 *   <li>书签私有（scope_type=0）仅 owner 可见，越权返回 3004。</li>
 * </ul>
 *
 * @author 项目实施组
 */
class GisP3ServiceTest {

    private GisFeatureTemplate template(long id, String code, int version, String defs) {
        GisFeatureTemplate t = new GisFeatureTemplate();
        t.setTemplateId(id);
        t.setTemplateCode(code);
        t.setTemplateName("模板" + id);
        t.setVersion(version);
        t.setFieldDefs(defs);
        return t;
    }

    @Test
    @DisplayName("P3-1 模板字段变更 → 新增版本（旧版本退休，版本号 +1，不原地改）")
    void templateChangeCreatesNewVersion() {
        GisTemplateMapper mapper = mock(GisTemplateMapper.class);
        when(mapper.selectTemplateById(1L)).thenReturn(template(1, "TPL_A", 2, "[{\"key\":\"name\"}]"));
        when(mapper.insertTemplate(any())).thenAnswer(inv -> {
            GisFeatureTemplate t = inv.getArgument(0);
            t.setTemplateId(99L);
            return 1;
        });
        GisTemplateService svc = new GisTemplateService(mapper);

        GisFeatureTemplate req = new GisFeatureTemplate();
        req.setTemplateId(1L);
        req.setTemplateName("模板1");
        req.setFieldDefs("[{\"key\":\"name\"},{\"key\":\"level\"}]");

        Long newId = svc.updateTemplate(req, "admin");

        // 必须调用 retireOldVersions 把旧版本标记退休
        verify(mapper).retireOldVersions(eq("TPL_A"));
        // 新版本 ID 与旧的不同
        assertThat(newId).isEqualTo(99L);
    }

    @Test
    @DisplayName("P3-2 模板必填校验：缺名称/编码/字段定义 → 1004")
    void templateValidatesRequired() {
        GisTemplateMapper mapper = mock(GisTemplateMapper.class);
        GisTemplateService svc = new GisTemplateService(mapper);

        GisFeatureTemplate noName = new GisFeatureTemplate();
        noName.setTemplateCode("X");
        noName.setFieldDefs("[]");
        assertThatThrownBy(() -> svc.insert(noName, "admin"))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_MISSING));
    }

    @Test
    @DisplayName("P3-3 模板分页 pageSize>200 → 1005（§1.4.3）")
    void templatePageSizeLimit() {
        GisTemplateMapper mapper = mock(GisTemplateMapper.class);
        GisTemplateService svc = new GisTemplateService(mapper);
        assertThatThrownBy(() -> svc.page(1, 500))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PAGE_INVALID));
    }

    @Test
    @DisplayName("P3-4 书签：私有书签他人访问 → 3004")
    void bookmarkPrivateAccessDenied() {
        GisBookmarkMapper mapper = mock(GisBookmarkMapper.class);
        GisBookmark b = new GisBookmark();
        b.setBookmarkId(1L);
        b.setScopeType("0");
        b.setOwnerId(100L);
        when(mapper.selectBookmarkById(1L)).thenReturn(b);
        GisBookmarkService svc = new GisBookmarkService(mapper);

        // 他人（userId=200）访问 → 越权
        assertThatThrownBy(() -> svc.getById(1L, 200L))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.RESOURCE_FORBIDDEN));
    }

    @Test
    @DisplayName("P3-5 书签：owner 本人访问私有书签正常")
    void bookmarkOwnerCanAccess() {
        GisBookmarkMapper mapper = mock(GisBookmarkMapper.class);
        GisBookmark b = new GisBookmark();
        b.setBookmarkId(1L);
        b.setScopeType("0");
        b.setOwnerId(100L);
        when(mapper.selectBookmarkById(1L)).thenReturn(b);
        GisBookmarkService svc = new GisBookmarkService(mapper);
        assertThat(svc.getById(1L, 100L).getBookmarkId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("P3-6 书签：删除他人书签 → 3004")
    void bookmarkDeleteOthersDenied() {
        GisBookmarkMapper mapper = mock(GisBookmarkMapper.class);
        when(mapper.deleteBookmark(eq(1L), eq(200L))).thenReturn(0);
        GisBookmarkService svc = new GisBookmarkService(mapper);
        assertThatThrownBy(() -> svc.delete(1L, 200L))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.RESOURCE_FORBIDDEN));
    }

    @Test
    @DisplayName("P3-7 书签：新增时 viewState 缺失 → 1004")
    void bookmarkRequiresViewState() {
        GisBookmarkMapper mapper = mock(GisBookmarkMapper.class);
        GisBookmarkService svc = new GisBookmarkService(mapper);
        GisBookmark b = new GisBookmark();
        b.setBookmarkName("测试书签");
        assertThatThrownBy(() -> svc.insert(b, 1L, 1L, "admin"))
                .isInstanceOf(GisBizException.class);
    }

    @Test
    @DisplayName("P3-8 书签分页 pageSize>200 → 1005")
    void bookmarkPageSizeLimit() {
        GisBookmarkMapper mapper = mock(GisBookmarkMapper.class);
        GisBookmarkService svc = new GisBookmarkService(mapper);
        assertThatThrownBy(() -> svc.page(1L, 1L, 1, 500))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PAGE_INVALID));
    }
}