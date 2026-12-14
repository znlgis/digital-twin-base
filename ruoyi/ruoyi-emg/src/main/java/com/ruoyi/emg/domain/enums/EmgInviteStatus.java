package com.ruoyi.emg.domain.enums;

/**
 * 房间邀请状态。
 *
 * <p>令牌一次性：接受后置 ACCEPTED，重复使用返回 6010（§8.2 末段「重复使用返回 6003」与
 * 错误码表冲突——6003 是房间已过期，与「令牌被复用」无关；错误码表 6010 的典型场景正是
 * 「使用过期令牌加入」，故取 6010，详设正文那一句按笔误处理）。</p>
 *
 * @author 项目实施组
 */
public enum EmgInviteStatus {

    /** 待使用 */
    PENDING,

    /** 已接受 */
    ACCEPTED,

    /** 已过期 */
    EXPIRED,

    /** 已撤销 */
    REVOKED
}
