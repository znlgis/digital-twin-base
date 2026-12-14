package com.ruoyi.emg.plot;

import java.util.Map;

/**
 * 回放首帧底图提供者（API-E804 的 P4 衔接点）。
 *
 * <p>依据：业务方案表 5-5「首帧来源：版本快照或空图」与详设 §8.5 步骤 3
 * 「加载最近版本快照摘要，快照缺失回退到全量留痕」。版本快照属方案域，
 * B1 交付时为空图实现，B3 已装配 {@code com.ruoyi.emg.scheme.EmgSchemeReplayBaseProvider}：
 * 有快照时返回 {@code mode=SNAPSHOT}，无快照仍回退为 {@code mode=EMPTY}，E804 响应结构不变。</p>
 *
 * <p><b>为什么方法带 fromSeq</b>：回放可以从任意序号开始（拖动进度条），
 * 提供者需要知道「回放到哪个位置」，才能选出「不晚于该序号」的最近一次版本快照；
 * 不带参数只能返回最新快照，会让从中间某点开始的回放先跳到未来状态再往回叠，
 * 视觉上会出现一次闪烁。</p>
 *
 * @author 项目实施组
 */
public interface EmgReplayBaseProvider {

    /**
     * 返回回放首帧底图。
     *
     * @param roomNo  房间号
     * @param fromSeq 回放起点序号（不含）
     * @return 底图对象；无法确定时返回空图对象（不得返回 null）
     */
    Map<String, Object> base(String roomNo, long fromSeq);
}
