package com.ruoyi.emg.domain.enums;

/**
 * 留痕操作类型（与 DDL 的 ck_emg_plot_log_op 逐字一致）。
 *
 * <p>为什么单独建枚举而不是在各处写字面量：补拉要把留痕 op_type 映射成 WebSocket 消息类型，
 * 映射表必须是一处可穷举的代码；散落字面量时漏一个分支就会让回放静默少一条事件。</p>
 *
 * @author 项目实施组
 */
public enum EmgPlotOpType {

    /** 新建 */
    CREATE,

    /** 修改 */
    UPDATE,

    /** 删除 */
    DELETE,

    /** 移动（几何变更，语义上仍属 UPDATE） */
    MOVE,

    /** 隐藏（视图级） */
    HIDE,

    /** 显示（视图级） */
    SHOW,

    /** 锁定 */
    LOCK,

    /** 解锁 */
    UNLOCK,

    /** 层级调整 */
    ZINDEX,

    /** 权限变更 */
    PERM,

    /** 动作绑定变更 */
    ACTION
}
