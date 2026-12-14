package com.ruoyi.emg.domain.vo;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

/**
 * 方案重放数据（E712）。
 *
 * <p>首帧为版本快照（业务方案 §5.5 表 5-9「快照为底、留痕为增量」），
 * 增量事件按房间序号区间返回。为什么把「首帧」和「增量」放在同一个响应里：
 * 前端进入回放要同时拿到两者才能渲染第一帧；分两次请求会出现
 * 「首帧已画、增量未到」的空白瞬间，也会让「跳到指定序号」需要两次往返。</p>
 *
 * @param schemeId     方案 ID
 * @param versionNo    使用的版本号
 * @param snapshotSeq  首帧对应序号
 * @param baseMode     首帧模式：SNAPSHOT 快照 / EMPTY 空图
 * @param plots        快照内图形数组
 * @param events       序号区间内的事件（已在服务端按页截断）
 * @param nextAfterSeq 下一页游标
 * @param maxSeq       可回放上界序号
 * @param hasMore      是否还有下一页
 * @author 项目实施组
 */
public record EmgSchemeReplayVo(Long schemeId, Integer versionNo, Long snapshotSeq, String baseMode,
                                JsonNode plots, List<EmgWsEnvelope> events, long nextAfterSeq,
                                long maxSeq, boolean hasMore) {
}
