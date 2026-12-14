package com.ruoyi.emg.domain.vo;

/**
 * 权限变更出参（API-E203）。
 *
 * <p>effectSeq 是该次变更在房间事件流中的序号：客户端据此判断「我的权限更新」是否已经
 * 通过广播到达（§7.3 序号处理规则），避免本地先切只读、又收到旧权限消息造成闪烁。</p>
 *
 * @param userId    被调整的用户 ID
 * @param perm      新的权限档
 * @param effectSeq 生效序号
 *
 * @author 项目实施组
 */
public record EmgMemberPermVo(Long userId, String perm, long effectSeq) {
}
