package com.ruoyi.emg.domain.dto;

import java.util.Map;

/**
 * 动作库新增/更新入参（E402/E403）。
 *
 * <p>params 用 Map 而不是固定字段：四类动作的参数键不同（见 {@code EmgActionType}），
 * 固定字段会导致每种类型都有一半字段是 null，且新增类型要改 DTO。
 * Map 的键与取值域由 {@code EmgActionParamsValidator} 统一校验，服务端为准（§6.6）。</p>
 *
 * @param actionName 动作名称，2 至 64 字
 * @param type       动作类型 BLINK/SCALE/ROTATE/PATH
 * @param params     默认参数
 * @param category   动作分类，可空
 * @param status     ON/OFF，可空（默认 ON）
 * @author 项目实施组
 */
public record EmgActionUpsertDto(String actionName, String type, Map<String, Object> params,
                                 String category, String status) {
}
