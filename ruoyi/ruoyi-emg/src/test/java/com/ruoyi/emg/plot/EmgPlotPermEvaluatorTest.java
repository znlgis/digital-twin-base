package com.ruoyi.emg.plot;

import com.ruoyi.emg.domain.entity.EmgPlot;
import com.ruoyi.emg.domain.entity.EmgPlotPerm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 图形级权限判定测试（详设 §5.5 表 5-6、业务方案 §5.5 表 5-6/5-7）。
 *
 * <p>覆盖六种状态组合的可见/可改口径，以及锁定越权规则：房主、创建者、图形 EDIT 授权者
 * 可越过锁定；VIEW 授权不可；ROLE 授权因缺少角色来源按 fail-closed 处理（不可见）。</p>
 *
 * @author 项目实施组
 */
class EmgPlotPermEvaluatorTest {

    private static final UUID PLOT_ID = UUID.fromString("6f1c2a90-3b7d-4c55-9e21-000000000001");
    private static final Long VIEWER = 10086L;
    private static final Long OWNER = 1L;
    private static final Long DEPT = 10L;

    private final EmgPlotPermEvaluator evaluator = new EmgPlotPermEvaluator();

    @Test
    @DisplayName("PUBLIC：任何成员可见可改（可改由席位权限另行控制）")
    void public_scope() {
        EmgPlot plot = plot("PUBLIC", 999L);
        assertThat(evaluator.canView(plot, VIEWER, DEPT, List.of())).isTrue();
        assertThat(evaluator.canEdit(plot, VIEWER, DEPT, List.of())).isTrue();
    }

    @Test
    @DisplayName("CUSTOM 无授权：不可见；创建者始终可见可改")
    void custom_without_grants() {
        EmgPlot plot = plot("CUSTOM", 999L);
        assertThat(evaluator.canView(plot, VIEWER, DEPT, List.of())).isFalse();
        assertThat(evaluator.canEdit(plot, VIEWER, DEPT, List.of())).isFalse();

        plot.setCreatedBy(VIEWER);
        assertThat(evaluator.canView(plot, VIEWER, DEPT, List.of())).isTrue();
        assertThat(evaluator.canEdit(plot, VIEWER, DEPT, List.of())).isTrue();
    }

    @Test
    @DisplayName("USER 授权：VIEW 只看，EDIT 可改")
    void user_grant() {
        EmgPlot plot = plot("CUSTOM", 999L);
        EmgPlotPerm view = grant("USER", VIEWER, "VIEW");
        assertThat(evaluator.canView(plot, VIEWER, DEPT, List.of(view))).isTrue();
        assertThat(evaluator.canEdit(plot, VIEWER, DEPT, List.of(view))).isFalse();

        EmgPlotPerm edit = grant("USER", VIEWER, "EDIT");
        assertThat(evaluator.canEdit(plot, VIEWER, DEPT, List.of(edit))).isTrue();
    }

    @Test
    @DisplayName("DEPT 授权按成员部门快照匹配；其他部门不可见")
    void dept_grant() {
        EmgPlot plot = plot("DEPT", 999L);
        EmgPlotPerm grant = grant("DEPT", DEPT, "VIEW");
        assertThat(evaluator.canView(plot, VIEWER, DEPT, List.of(grant))).isTrue();
        assertThat(evaluator.canView(plot, VIEWER, 30L, List.of(grant))).isFalse();
        assertThat(evaluator.canView(plot, VIEWER, null, List.of(grant))).isFalse();
    }

    @Test
    @DisplayName("ROLE 授权按 fail-closed 处理：只存不算，不因它放行")
    void role_grant_is_ignored() {
        EmgPlot plot = plot("CUSTOM", 999L);
        EmgPlotPerm grant = grant("ROLE", 8L, "EDIT");
        assertThat(evaluator.canView(plot, VIEWER, DEPT, List.of(grant))).isFalse();
        assertThat(evaluator.canEdit(plot, VIEWER, DEPT, List.of(grant))).isFalse();
    }

    @Test
    @DisplayName("锁定越权：房主/创建者/EDIT 授权者可越过，VIEW 授权与外人不可")
    void lock_bypass() {
        EmgPlot plot = plot("CUSTOM", 999L);
        assertThat(evaluator.canBypassLock(plot, OWNER, OWNER, DEPT, List.of())).isTrue();

        plot.setCreatedBy(VIEWER);
        assertThat(evaluator.canBypassLock(plot, OWNER, VIEWER, DEPT, List.of())).isTrue();

        EmgPlot plot2 = plot("CUSTOM", 999L);
        assertThat(evaluator.canBypassLock(plot2, OWNER, VIEWER, DEPT,
                List.of(grant("USER", VIEWER, "EDIT")))).isTrue();
        assertThat(evaluator.canBypassLock(plot2, OWNER, VIEWER, DEPT,
                List.of(grant("USER", VIEWER, "VIEW")))).isFalse();
    }

    @Test
    @DisplayName("作用域缺省按 PUBLIC（与数据库列默认值一致）")
    void default_scope() {
        EmgPlot plot = plot(null, 999L);
        assertThat(evaluator.scopeOf(plot)).isEqualTo(com.ruoyi.emg.domain.enums.EmgPlotPermScope.PUBLIC);
    }

    private EmgPlot plot(String scope, Long createdBy) {
        EmgPlot plot = new EmgPlot();
        plot.setPlotId(PLOT_ID);
        plot.setPermScope(scope);
        plot.setCreatedBy(createdBy);
        return plot;
    }

    private EmgPlotPerm grant(String targetType, Long targetId, String perm) {
        EmgPlotPerm grant = new EmgPlotPerm();
        grant.setPlotId(PLOT_ID);
        grant.setTargetType(targetType);
        grant.setTargetId(targetId);
        grant.setPerm(perm);
        return grant;
    }
}
