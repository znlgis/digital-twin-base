package com.ruoyi.emg.domain.enums;

/**
 * 成员记录状态。
 *
 * <p>被移除与主动退出都保留记录（逻辑状态），不物理删除：留痕要能回放到「谁在什么时候被移出」，
 * 重连时也要能凭记录判断返回 6009 还是允许再次加入（§8.3 表 8-3）。</p>
 *
 * @author 项目实施组
 */
public enum EmgMemberStatus {

    /** 正常在册：可连接、可操作 */
    ACTIVE,

    /** 被房主或管理员移除：重连与再加入一律 6009 */
    REMOVED,

    /** 主动退出：允许通过邀请或再次加入回到 ACTIVE */
    QUIT
}
