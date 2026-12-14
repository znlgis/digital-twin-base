package com.ruoyi.emg.domain.dto;

import java.util.Map;

/**
 * 图形动作绑定入参（E405）。
 *
 * <p>durationMs / loopCount 显式给在绑定层而不是塞进 params：它们参与服务端校验
 * （500—60000 毫秒、0—99 次，业务方案表 5-15），放进 params 后校验要先把 Map 解一层，
 * 失败时报错位置也不好定位。</p>
 *
 * @param actionId   动作库 ID
 * @param params     覆盖参数，可空（空则用动作库默认参数）
 * @param durationMs 单次播放时长毫秒，可空（取动作类型默认值）
 * @param loopCount  循环次数 0—99，可空
 * @param override   已存在绑定时是否覆盖（false 时重复绑定返回 6019）
 * @author 项目实施组
 */
public record EmgActionBindDto(Long actionId, Map<String, Object> params, Integer durationMs,
                               Integer loopCount, Boolean override) {
}
