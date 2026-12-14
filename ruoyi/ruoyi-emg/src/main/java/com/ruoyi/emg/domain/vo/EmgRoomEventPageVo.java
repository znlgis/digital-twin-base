package com.ruoyi.emg.domain.vo;

import java.util.List;

/**
 * 补拉结果（GET /api/emg/room/{roomNo}/events）。
 *
 * <p>依据：详设 V1.0 §6.10 末段——单次上限 1000 条，超出时返回 nextAfterSeq 供继续拉取，
 * 结果按序号升序。B0 默认单页 500（§14.3 emg.log.replay-batch 默认 500），
 * 硬上限仍为 1000。</p>
 *
 * <p><b>为什么把 maxSeq 也返回</b>：客户端补完后要判断「是否追平」，
 * 若只给 nextAfterSeq，追平与「还有一批」在响应上无法区分；
 * 带上房间当前最大序号，前端一次比较即可决定是否切换实时流（§7.3 连接状态机）。</p>
 *
 * @param events       事件列表，按 seq 升序，可能为空
 * @param nextAfterSeq 下一次补拉的起点（本批最后一条的 seq，无事件时等于入参 afterSeq）
 * @param maxSeq       房间当前最大序号，0 表示房间还没有事件
 * @param hasMore      是否还有更多事件
 *
 * @author 项目实施组
 */
public record EmgRoomEventPageVo(List<EmgWsEnvelope> events, long nextAfterSeq, long maxSeq, boolean hasMore) {
}
