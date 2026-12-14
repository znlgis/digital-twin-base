package com.ruoyi.emg.library;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.domain.entity.EmgCardTemplate;
import com.ruoyi.emg.domain.entity.EmgPlot;
import com.ruoyi.emg.domain.vo.EmgPlotCardVo;
import com.ruoyi.emg.mapper.EmgCardTemplateMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 卡片渲染测试（E310 的库域实现）。
 *
 * <p>覆盖任务书要求的「E310 卡片取数」：静态字段、图形属性字段、api 字段降级为占位符、
 * 外链跳转被拒绝、模板不存在/个人模板不可见时返回 null（调用方回 6114）。</p>
 *
 * @author 项目实施组
 */
class EmgCardTemplateResolverTest {

    private static final UUID PLOT_ID = UUID.fromString("6f1c2a90-3b7d-4c55-9e21-000000000001");
    private static final Long VIEWER_ID = 10086L;
    private static final Long TPL_ID = 71L;

    private final EmgCardTemplateMapper cardTemplateMapper = mock(EmgCardTemplateMapper.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final EmgCardTemplateResolver resolver = new EmgCardTemplateResolver(cardTemplateMapper,
            objectMapper);

    @Test
    @DisplayName("E310：静态与图形属性字段按模板取值，api 字段降级为占位符")
    void resolve_renders_static_and_geom_fields() {
        when(cardTemplateMapper.selectById(TPL_ID)).thenReturn(template("SYSTEM", VIEWER_ID,
                "{\"primary\":\"#FF3B30\",\"label\":\"化工园区\"}",
                "[{\"key\":\"name\",\"label\":\"名称\",\"source\":\"static\",\"value\":\"甲类仓库\"},"
                + "{\"key\":\"zindex\",\"label\":\"层号\",\"source\":\"geom\",\"pathExpr\":\"zindex\"},"
                + "{\"key\":\"level\",\"label\":\"等级\",\"source\":\"api\",\"apiPath\":\"/api/x\"}]",
                "/emg/scheme/{name}"));

        EmgPlotCardVo card = resolver.resolve(plot(), VIEWER_ID);
        assertThat(card).isNotNull();
        assertThat(card.plotId()).isEqualTo(PLOT_ID);
        assertThat(card.tplName()).isEqualTo("重点目标卡片");
        assertThat(card.fields()).hasSize(3);
        Map<String, Object> name = card.fields().get(0);
        assertThat(name).containsEntry("key", "name").containsEntry("value", "甲类仓库");
        Map<String, Object> zindex = card.fields().get(1);
        assertThat(zindex).containsEntry("value", "100");
        Map<String, Object> level = card.fields().get(2);
        assertThat(level).containsEntry("value", "—");
        assertThat(card.jumpUrl()).isEqualTo("/emg/scheme/甲类仓库");
    }

    @Test
    @DisplayName("E310：跳转模板含 javascript 伪协议时拒绝渲染（jumpUrl 为空）")
    void resolve_rejects_javascript_jump_url() {
        when(cardTemplateMapper.selectById(TPL_ID)).thenReturn(template("SYSTEM", VIEWER_ID, "{}",
                "[{\"key\":\"name\",\"label\":\"名称\",\"source\":\"static\",\"value\":\"x\"}]",
                "javascript:alert({name})"));
        EmgPlotCardVo card = resolver.resolve(plot(), VIEWER_ID);
        assertThat(card.jumpUrl()).isNull();
    }

    @Test
    @DisplayName("E310：模板不存在返回 null（调用方回 6114）")
    void resolve_returns_null_for_missing_template() {
        when(cardTemplateMapper.selectById(TPL_ID)).thenReturn(null);
        assertThat(resolver.resolve(plot(), VIEWER_ID)).isNull();
    }

    @Test
    @DisplayName("E310：他人个人模板不可见，返回 null")
    void resolve_returns_null_for_other_personal_template() {
        when(cardTemplateMapper.selectById(TPL_ID)).thenReturn(template("PERSONAL", 999L, "{}",
                "[{\"key\":\"name\",\"label\":\"名称\",\"source\":\"static\",\"value\":\"x\"}]", null));
        assertThat(resolver.resolve(plot(), VIEWER_ID)).isNull();
    }

    @Test
    @DisplayName("E310：图形未绑定卡片模板时返回 null")
    void resolve_returns_null_when_plot_has_no_template() {
        EmgPlot plot = plot();
        plot.setCardTplId(null);
        assertThat(resolver.resolve(plot, VIEWER_ID)).isNull();
    }

    /**
     * 图形。
     *
     * @return 图形
     */
    private EmgPlot plot() {
        EmgPlot plot = new EmgPlot();
        plot.setPlotId(PLOT_ID);
        plot.setPlotType("ICON");
        plot.setCardTplId(TPL_ID);
        plot.setZindex(100);
        plot.setStyle("{\"primary\":\"#FF3B30\",\"label\":\"化工园区\"}");
        return plot;
    }

    /**
     * 卡片模板。
     *
     * @param scope  作用域
     * @param owner  属主
     * @param style  未使用（保留签名便于后续扩展）
     * @param fields 字段定义
     * @param jump   跳转模板
     * @return 模板
     */
    private EmgCardTemplate template(String scope, Long owner, String style, String fields, String jump) {
        EmgCardTemplate template = new EmgCardTemplate();
        template.setCardTplId(TPL_ID);
        template.setTplName("重点目标卡片");
        template.setEventType("FIRE");
        template.setScope(scope);
        template.setOwnerId(owner);
        template.setStatus("ON");
        template.setFields(fields);
        template.setJumpUrlTpl(jump);
        return template;
    }
}
