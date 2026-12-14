package com.ruoyi.emg.plot;

import com.ruoyi.emg.domain.entity.EmgPlot;
import com.ruoyi.emg.domain.vo.EmgPlotCardVo;

/**
 * 卡片渲染数据提供者（API-E310 的 P4 衔接点）。
 *
 * <p>卡片模板表（emg_card_template）属于库域，由 E1_3 脚本在 P4 创建；B1 只负责
 * 「图形是否存在、是否可见」与「把模板定义渲染成取值结果」这两步的编排。
 * 抽出接口而不是让 B1 直接查模板表，有两个原因：</p>
 *
 * <ul>
 *   <li><b>不跨阶段建表依赖</b>：B1 的验收环境里没有 E1_3，直接写 SQL 会让 E310 在
 *       B1 阶段只能报「表不存在」；接口化后 B1 返回 6114（数据不存在或不可见），
 *       语义正确且不暴露内部实现；</li>
 *   <li><b>渲染逻辑只在库域一处</b>：模板字段的 source=static/api/geom 三分支、
 *       超时降级占位符、外链拒绝（§4.4 末段）都是库域的规则，放在标绘域会让
 *       「模板」同时存在两套实现。</li>
 * </ul>
 *
 * <p>实现方（B2 已交付）：{@code com.ruoyi.emg.library.EmgCardTemplateResolver}——
 * 按 cardTplId 读模板、按字段 source 取值、替换 jumpUrl 占位符、外链一律拒绝；
 * 返回值中的 plotId 回填当前图形，调用方无需再拼一次。</p>
 *
 * @author 项目实施组
 */
public interface EmgPlotCardResolver {

    /**
     * 渲染卡片数据。
     *
     * @param plot     图形（已通过存在性与可见性校验）
     * @param viewerId 查看者用户 ID
     * @return 卡片渲染数据；模板不存在或不可见时返回 null（调用方回 6114）
     */
    EmgPlotCardVo resolve(EmgPlot plot, Long viewerId);
}
