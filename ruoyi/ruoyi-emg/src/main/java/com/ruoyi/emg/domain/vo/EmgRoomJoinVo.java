package com.ruoyi.emg.domain.vo;

/**
 * 加入房间出参（API-E105，详设 §6.3 表 6-5）。
 *
 * <p>wsUrl 由服务端拼好返回，而不是前端自己拼：实时端点的路径含房间号，
 * 若前端各页面各拼一次，一旦网关前缀变化就会有人漏改。
 * maxSeq 用于握手时携带 lastSeq，避免连上之后立刻触发一次补拉。</p>
 *
 * @param roomNo 房间号
 * @param perm   加入后的权限档
 * @param wsUrl  实时通道地址（同源相对路径）
 * @param maxSeq 房间当前最大序号
 *
 * @author 项目实施组
 */
public record EmgRoomJoinVo(String roomNo, String perm, String wsUrl, long maxSeq) {
}
