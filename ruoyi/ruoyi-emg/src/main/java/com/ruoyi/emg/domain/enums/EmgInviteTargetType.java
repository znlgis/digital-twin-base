package com.ruoyi.emg.domain.enums;

/**
 * 邀请与授权的对象类型。
 *
 * <p>邀请（emg_room_invite）与图形级授权（emg_plot_perm）共用同一组对象类型，
 * 因此只维护一份枚举：两处取值一旦分叉，前端下拉与后端校验就会对不上。</p>
 *
 * @author 项目实施组
 */
public enum EmgInviteTargetType {

    /** 用户 */
    USER,

    /** 部门 */
    DEPT,

    /** 角色 */
    ROLE
}
