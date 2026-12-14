package com.ruoyi.emg.domain.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;

import java.util.Map;

/**
 * 修改图形入参（API-E303，详设 V1.0 表 6-9）。
 *
 * <p>versionNo 必填且必须与库内一致，否则回 6013 并附带最新版本内容：标绘是「后写覆盖加版本号」
 * 的组合策略，没有版本号就无法区分「用户基于旧图改的」与「用户确认后覆盖的」（§8.4 表 8-4）。</p>
 *
 * <p>其余字段为空表示「本次不改」。因此本接口无法把 iconId/cardTplId 清空——业务上没有
 * 「去掉图标」的独立场景（改类型或删图即可），为它引入哨兵值只会让 patch 语义变得难以推理。
 * 快照只记录发生变化的字段（§5.4 关键规则），空值字段不会进入 patch。</p>
 *
 * <p><b>为什么没有 zindex</b>：层级调整是独立接口 E307（批量、有 200 条上限、需要整表重排），
 * 放进 E303 会出现「单条改层级走版本号、批量改层级不走版本号」两套口径。
 * 详设表 6-9 也只给 E307 列了 items，没有给 E303 列 zindex。</p>
 *
 * @param versionNo 客户端持有的版本号，必填
 * @param plotType  图形类型，可空表示不改
 * @param geom      新几何，可空表示不移动
 * @param style     新样式，可空表示不改
 * @param iconId    图标 ID，可空表示不改
 * @param textId    文本模板 ID，可空表示不改
 * @param permScope 权限作用域，可空表示不改
 * @param cardTplId 卡片模板 ID，可空表示不改
 *
 * @author 项目实施组
 */
public record EmgPlotUpdateDto(
        @NotNull(message = "versionNo 不能为空") Integer versionNo,
        String plotType,
        JsonNode geom,
        Map<String, Object> style,
        Long iconId,
        Long textId,
        String permScope,
        Long cardTplId) {
}