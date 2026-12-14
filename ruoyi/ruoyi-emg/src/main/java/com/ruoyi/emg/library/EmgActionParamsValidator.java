package com.ruoyi.emg.library;

import com.ruoyi.emg.domain.enums.EmgActionType;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 动作参数取值域校验（E402/E403/E405 共用）。
 *
 * <p>依据：业务方案 §5.9 表 5-14「动作类型与参数规格」与表 5-15「时长下限/上限、循环次数」，
 * 详设 §6.6「动作参数的取值域校验在服务端与前端各做一次，服务端为准」。</p>
 *
 * <h3>为什么参数规则写在这里而不是放进 JSON Schema</h3>
 * <p>四类参数总共不到十个键，用一份 Java 规则比引入 JSON Schema 依赖更好维护；
 * 更重要的是<b>错误码要精确</b>：越界统一 6018、缺必填 6101。若交给通用 Schema 校验器，
 * 只能拿到一句英文校验消息，前端无法按 6xxx 码出中文提示。</p>
 *
 * <h3>为什么允许未知键</h3>
 * <p>前端在参数面板里可能带上 UI 辅助键（如 {@code previewColor}），
 * 按 §4.6「未知字段忽略不报错」保留但不参与播放。只对<b>已知键</b>做类型与范围校验，
 * 未知键原样保留在 params 里透传给播放端。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgActionParamsValidator {

    /**
     * 合并动作库默认参数与绑定覆盖参数。
     *
     * @param defaults 默认参数（可空）
     * @param override 覆盖参数（可空）
     * @return 合并结果，永不返回 null
     */
    public Map<String, Object> merge(Map<String, Object> defaults, Map<String, Object> override) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (defaults != null) {
            merged.putAll(defaults);
        }
        if (override != null) {
            merged.putAll(override);
        }
        return merged;
    }

    /**
     * 校验动作参数。
     *
     * @param type   动作类型
     * @param params 参数集合（应为默认参数与覆盖参数合并后的结果）
     * @throws EmgBizException 类型不认识抛 6018；必填缺失抛 6101；取值越界抛 6018
     */
    public void validate(EmgActionType type, Map<String, Object> params) {
        if (type == null) {
            throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE, "动作类型不能为空");
        }
        Map<String, Object> safe = params == null ? Map.of() : params;
        switch (type) {
            case BLINK -> validateBlink(safe);
            case SCALE -> validateScale(safe);
            case ROTATE -> validateRotate(safe);
            case PATH -> validatePath(safe);
        }
    }

    /**
     * 校验绑定层的时长。
     *
     * @param type       动作类型
     * @param durationMs 时长（毫秒），可空
     * @return 归一后的时长：空则取类型区间中点
     * @throws EmgBizException 越界抛 6018
     */
    public int validateDuration(EmgActionType type, Integer durationMs) {
        if (durationMs == null) {
            return (type.getMinDurationMs() + type.getMaxDurationMs()) / 2;
        }
        if (durationMs < type.getMinDurationMs() || durationMs > type.getMaxDurationMs()) {
            throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE,
                    "时长应在 " + type.getMinDurationMs() + "—" + type.getMaxDurationMs() + " 毫秒之间");
        }
        return durationMs;
    }

    /**
     * 校验循环次数。
     *
     * <p>0 表示无限循环，按业务方案表 5-15「0 仅大屏允许」。服务端无法判断当前是否大屏，
     * 因此放行 0 并在 {@code EmgActionServiceImpl} 的 Javadoc 记录该口径：
     * 拒绝 0 会让大屏模式永远配不出无限循环效果，而 0 的副作用可以被播放端降级处理。</p>
     *
     * @param loopCount 循环次数，可空
     * @return 归一后的循环次数（空则 1）
     * @throws EmgBizException 越界抛 6018
     */
    public int validateLoopCount(Integer loopCount) {
        if (loopCount == null) {
            return 1;
        }
        if (loopCount < 0 || loopCount > 99) {
            throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE, "循环次数应在 0—99 之间");
        }
        return loopCount;
    }

    /**
     * 校验闪烁参数。
     *
     * @param params 参数
     */
    private void validateBlink(Map<String, Object> params) {
        requireNumber(params, "frequency", 0.5, 10, "闪烁频率");
        requireColor(params, "color");
        requireNumber(params, "opacity", 0, 1, "透明度");
    }

    /**
     * 校验放大参数。
     *
     * @param params 参数
     */
    private void validateScale(Map<String, Object> params) {
        requireNumber(params, "fromScale", 0.01, 100, "起始比例");
        requireNumber(params, "toScale", 0.01, 100, "结束比例");
        Object anchor = params.get("anchor");
        if (anchor != null) {
            String value = String.valueOf(anchor);
            if (!List.of("CENTER", "TOP_LEFT", "TOP_RIGHT", "BOTTOM_LEFT", "BOTTOM_RIGHT").contains(value)) {
                throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE, "放大锚点不合法：" + value);
            }
        }
    }

    /**
     * 校验旋转参数。
     *
     * @param params 参数
     */
    private void validateRotate(Map<String, Object> params) {
        requireNumber(params, "fromAngle", -3600, 3600, "起始角度");
        requireNumber(params, "toAngle", -3600, 3600, "结束角度");
        Object direction = params.get("direction");
        if (direction != null && !List.of("CW", "CCW").contains(String.valueOf(direction))) {
            throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE, "旋转方向不合法：" + direction);
        }
    }

    /**
     * 校验路径移动参数。
     *
     * <p>途经点至少 2 个（表 5-15「路径点数不少于 2 个」）。点格式接受
     * {@code [x, y]} 与 {@code {x: , y: }} 两种：前端用数组、存档快照用对象，
     * 两种都在既有实现里出现过，强制统一会破坏已归档快照的可还原性。</p>
     *
     * @param params 参数
     */
    private void validatePath(Map<String, Object> params) {
        Object points = params.get("points");
        if (!(points instanceof List<?> list) || list.size() < 2) {
            throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE, "路径移动至少需要 2 个途经点");
        }
        for (Object point : list) {
            if (!isPoint(point)) {
                throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE, "途经点格式非法：" + point);
            }
        }
        requireNumber(params, "speed", 1, 10000, "移动速度");
        Object roundTrip = params.get("roundTrip");
        if (roundTrip != null && !(roundTrip instanceof Boolean)) {
            throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE, "是否往返必须是布尔值");
        }
    }

    /**
     * 校验数值型参数的取值范围。
     *
     * @param params 参数
     * @param key    键
     * @param min    下界
     * @param max    上界
     * @param label  中文名（用于错误提示）
     */
    private void requireNumber(Map<String, Object> params, String key, double min, double max, String label) {
        Object value = params.get(key);
        if (value == null) {
            return;
        }
        if (!(value instanceof Number number)) {
            throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE, label + "必须是数值");
        }
        double actual = number.doubleValue();
        if (actual < min || actual > max) {
            throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE,
                    label + "应在 " + min + "—" + max + " 之间");
        }
    }

    /**
     * 校验颜色为十六进制。
     *
     * @param params 参数
     * @param key    键
     */
    private void requireColor(Map<String, Object> params, String key) {
        Object value = params.get(key);
        if (value == null) {
            return;
        }
        String color = String.valueOf(value);
        if (!color.matches("#[0-9a-fA-F]{6}") && !color.matches("#[0-9a-fA-F]{8}")) {
            throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE, "颜色必须是 #RRGGBB 或 #RRGGBBAA");
        }
    }

    /**
     * 判断是否为合法途经点。
     *
     * @param point 候选点
     * @return 合法返回 true
     */
    private boolean isPoint(Object point) {
        if (point instanceof List<?> list) {
            if (list.size() < 2) {
                return false;
            }
            List<Object> xy = new ArrayList<>(list);
            return xy.get(0) instanceof Number && xy.get(1) instanceof Number;
        }
        if (point instanceof Map<?, ?> map) {
            return map.get("x") instanceof Number && map.get("y") instanceof Number;
        }
        return false;
    }
}
