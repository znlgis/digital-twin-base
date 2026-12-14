package com.ruoyi.emg.domain.vo;

import java.util.List;
import java.util.Map;

/**
 * 回放分页结果（API-E804 出参）。
 *
 * <p>依据：详设 V1.0 §6.9 与 §8.5 表 8-6。回放 = 快照底图 + 留痕增量：
 * base 是「本次回放的起始状态」，事件是「从 afterSeq 起按 seq 叠加的增量」。
 * 单页不超过 500 条（表 4-7），1 万条留痕按 20 页拉完，前端预取下一页即可在 30 秒内播完。</p>
 *
 * <p><b>为什么 base 由接口返回而不是让前端自己找版本</b>：首帧来源是「版本快照或空图」
 * （业务方案表 5-5），版本快照属方案域（P4）；把 base 做成可替换的提供者后，
 * B1 先返回空图，P4 接上快照时接口形状不变，前端不需要改。</p>
 *
 * @param events       事件列表，按 seq 升序，与实时流同信封
 * @param nextAfterSeq 下一次拉取起点
 * @param maxSeq       本次回放上界（含）
 * @param hasMore      是否还有更多
 * @param base         首帧底图（快照或空图），结构由提供者定义
 *
 * @author 项目实施组
 */
public record EmgPlotReplayVo(List<EmgWsEnvelope> events, long nextAfterSeq, long maxSeq, boolean hasMore,
                              Map<String, Object> base) {
}
