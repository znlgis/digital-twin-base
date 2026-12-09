package com.ruoyi.gis.permission;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.domain.GisLayer;
import com.ruoyi.gis.mapper.GisLayerPermissionMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 图层权限判定验证（§6.5）。
 *
 * <p>判定顺序：管理员放行 → 显式授权（三类主体并集取最高）→ 公开图层 READ → 默认拒绝。</p>
 *
 * <p><b>默认拒绝</b>是核心安全属性：漏配权限时应"看不见"而不是"全可见"。</p>
 *
 * @author 项目实施组
 */
class LayerPermissionEvaluatorTest {

    private GisLayer layer(long id, String isPublic) {
        GisLayer l = new GisLayer();
        l.setLayerId(id);
        l.setIsPublic(isPublic);
        return l;
    }

    private LayerPermissionEvaluator evaluator(String granted) {
        GisLayerPermissionMapper mapper = mock(GisLayerPermissionMapper.class);
        when(mapper.selectMaxPermLevel(any(), any(), any(), any())).thenReturn(granted);
        return new LayerPermissionEvaluator(mapper);
    }

    @Test
    @DisplayName("P308-1 管理员 → MANAGE（不做任何过滤）")
    void adminAlwaysManage() {
        LayerPermissionEvaluator e = evaluator(null);
        assertThat(e.evaluate(layer(1, "0"), 1L, List.of(), 1L, true)).isEqualTo("MANAGE");
    }

    @Test
    @DisplayName("P308-2 显式 USER 授权 → 返回授权级别")
    void explicitGrantReturned() {
        LayerPermissionEvaluator e = evaluator("EDIT");
        assertThat(e.evaluate(layer(1, "0"), 2L, List.of(), 1L, false)).isEqualTo("EDIT");
    }

    @Test
    @DisplayName("P308-3 公开图层无显式授权 → READ")
    void publicLayerGivesRead() {
        LayerPermissionEvaluator e = evaluator(null);
        assertThat(e.evaluate(layer(1, "1"), 2L, List.of(), 1L, false)).isEqualTo("READ");
    }

    @Test
    @DisplayName("P308-4 私有图层无授权 → 默认拒绝（null）")
    void privateLayerDeniedByDefault() {
        LayerPermissionEvaluator e = evaluator(null);
        assertThat(e.evaluate(layer(1, "0"), 2L, List.of(), 1L, false))
                .as("漏配权限时必须看不见，而不是全可见").isNull();
    }

    @Test
    @DisplayName("P308-5 权限级别比较：MANAGE > EDIT > READ > null")
    void permissionRankOrder() {
        LayerPermissionEvaluator e = evaluator(null);
        assertThat(e.rank("MANAGE")).isEqualTo(3);
        assertThat(e.rank("EDIT")).isEqualTo(2);
        assertThat(e.rank("READ")).isEqualTo(1);
        assertThat(e.rank(null)).isZero();

        assertThat(e.meets("MANAGE", "EDIT")).isTrue();
        assertThat(e.meets("EDIT", "EDIT")).isTrue();
        assertThat(e.meets("READ", "EDIT")).isFalse();
        assertThat(e.meets(null, "READ")).isFalse();
    }

    @Test
    @DisplayName("P308-6 权限不足抛 3003")
    void assertPermittedThrows() {
        LayerPermissionEvaluator e = evaluator(null);
        assertThatThrownBy(() -> e.assertPermitted(layer(1, "0"), 2L, List.of(), 1L, false, "EDIT", "编辑"))
                .isInstanceOf(GisBizException.class)
                .hasMessageContaining("无权");
    }

    @Test
    @DisplayName("P308-7 权限足够时不抛异常")
    void assertPermittedPasses() {
        LayerPermissionEvaluator e = evaluator("MANAGE");
        // 不抛即通过
        e.assertPermitted(layer(1, "0"), 2L, List.of(), 1L, false, "EDIT", "编辑");
        assertThat(true).isTrue();
    }
}