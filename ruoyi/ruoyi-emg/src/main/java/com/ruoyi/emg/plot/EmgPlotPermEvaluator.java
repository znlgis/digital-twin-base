package com.ruoyi.emg.plot;

import com.ruoyi.emg.domain.entity.EmgPlot;
import com.ruoyi.emg.domain.entity.EmgPlotPerm;
import com.ruoyi.emg.domain.enums.EmgPlotGrantPerm;
import com.ruoyi.emg.domain.enums.EmgPlotGrantTarget;
import com.ruoyi.emg.domain.enums.EmgPlotPermScope;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 图形级权限判定（详设 V1.0 §5.5 表 5-6，业务方案 §5.5 关键规则）。
 *
 * <p>判定分三层，顺序固定：<b>房间成员权限</b>（由 {@code EmgRoomAccessGuard} 负责，VIEW/PLOT/EDIT）
 * → <b>图形级可见/可编辑</b>（本类）→ <b>图形锁</b>（本类）。为什么固定顺序：
 * 成员权限是「能不能进这局」，图形权限是「能不能看/改这张图」，图形锁是「这张图是不是
 * 暂时冻结」。顺序错了会给出误导性错误码——对一个无权查看的图形回 6012（已锁定）
 * 等于告诉越权者「这个图形存在且被锁定」。</p>
 *
 * <h3>为什么 PUBLIC 图形的 canEdit 恒为 true</h3>
 * PUBLIC 只约束「可见性」，不约束编辑：编辑能力由成员席位权限（≥PLOT）决定，
 * 再叠加图形锁。若把 PUBLIC 的 canEdit 也按「无授权记录即不可改」处理，
 * 所有 PUBLIC 图形在库里没有授权行时都会变成只读，与 §5.5 F7-05「锁定优先于权限」
 * 的表述相反。</p>
 *
 * <h3>为什么创建者视为 EDIT</h3>
 * CUSTOM 图形一旦被设为逐条授权，创建者若不在授权列表里就会立刻失去自己的图形，
 * 且没有任何人能把它改回来（授权管理需要 EDIT 成员权限，但内容修改需要图形 EDIT）。
 * 把创建者视为 EDIT 是唯一能自洽的口径。</p>
 *
 * <h3>ROLE 为什么不算</h3>
 * 成员快照只有 deptId，没有角色 ID；把 ROLE 授权当作生效会导致「谁都能看」
 * 或「谁都看不到」两种错误之一。按 fail-closed 处理：ROLE 授权保留在库里，
 * 等 P4 或平台补出角色来源后再参与判定（见 {@code EmgPlotPerm} 类注释）。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgPlotPermEvaluator {

    /**
     * 判断图形对查看者是否可见。
     *
     * @param plot          图形
     * @param viewerId      查看者用户 ID
     * @param viewerDeptId  查看者部门 ID（成员快照），可空
     * @param grants        该图形的授权列表，可空视为空列表
     * @return 可见返回 true
     */
    public boolean canView(EmgPlot plot, Long viewerId, Long viewerDeptId, List<EmgPlotPerm> grants) {
        if (plot == null || viewerId == null) {
            return false;
        }
        if (viewerId.equals(plot.getCreatedBy())) {
            return true;
        }
        if (scopeOf(plot) == EmgPlotPermScope.PUBLIC) {
            return true;
        }
        return hasGrant(grants, viewerId, viewerDeptId, false);
    }

    /**
     * 判断查看者是否有权修改图形内容。
     *
     * @param plot         图形
     * @param viewerId     查看者用户 ID
     * @param viewerDeptId 查看者部门 ID，可空
     * @param grants       授权列表
     * @return 可编辑返回 true
     */
    public boolean canEdit(EmgPlot plot, Long viewerId, Long viewerDeptId, List<EmgPlotPerm> grants) {
        if (!canView(plot, viewerId, viewerDeptId, grants)) {
            return false;
        }
        if (viewerId.equals(plot.getCreatedBy())) {
            return true;
        }
        if (scopeOf(plot) == EmgPlotPermScope.PUBLIC) {
            return true;
        }
        return hasGrant(grants, viewerId, viewerDeptId, true);
    }

    /**
     * 判断查看者能否越过图形锁执行写入。
     *
     * <p>依据：§6.5 正文「图形被锁定时，除房主与授权者外的写入一律返回 6012」与
     * 业务方案 §5.5「锁定优先于权限」。房主是房间层面的兜底角色，即使没有图形授权也必须
     * 能解锁——否则一个误锁的图形会把整个房间卡死。授权者指图形级 EDIT 授权（USER/DEPT），
     * 创建者按本类注释的口径同样视为授权者。</p>
     *
     * @param plot         图形
     * @param roomOwnerId  房间房主用户 ID
     * @param viewerId     查看者用户 ID
     * @param viewerDeptId 查看者部门 ID，可空
     * @param grants       授权列表
     * @return 可写入锁定图形返回 true
     */
    public boolean canBypassLock(EmgPlot plot, Long roomOwnerId, Long viewerId, Long viewerDeptId,
                                 List<EmgPlotPerm> grants) {
        if (viewerId == null) {
            return false;
        }
        if (viewerId.equals(roomOwnerId) || viewerId.equals(plot.getCreatedBy())) {
            return true;
        }
        return hasGrant(grants, viewerId, viewerDeptId, true);
    }

    /**
     * 解析图形作用域，缺省按 PUBLIC（与数据库列默认值一致）。
     *
     * @param plot 图形
     * @return 作用域
     */
    public EmgPlotPermScope scopeOf(EmgPlot plot) {
        return EmgPlotPermScope.fromCode(plot.getPermScope()).orElse(EmgPlotPermScope.PUBLIC);
    }

    /**
     * 是否存在匹配的授权。
     *
     * @param grants       授权列表
     * @param viewerId     用户 ID
     * @param viewerDeptId 部门 ID
     * @param requireEdit  是否只认 EDIT 档
     * @return 命中返回 true
     */
    private boolean hasGrant(List<EmgPlotPerm> grants, Long viewerId, Long viewerDeptId, boolean requireEdit) {
        if (grants == null || grants.isEmpty()) {
            return false;
        }
        for (EmgPlotPerm grant : grants) {
            if (grant == null || grant.getTargetId() == null) {
                continue;
            }
            EmgPlotGrantTarget target = EmgPlotGrantTarget.fromCode(grant.getTargetType()).orElse(null);
            if (target == EmgPlotGrantTarget.ROLE) {
                continue;
            }
            boolean matched = (target == EmgPlotGrantTarget.USER && grant.getTargetId().equals(viewerId))
                    || (target == EmgPlotGrantTarget.DEPT && viewerDeptId != null
                        && grant.getTargetId().equals(viewerDeptId));
            if (!matched) {
                continue;
            }
            if (!requireEdit) {
                return true;
            }
            if (EmgPlotGrantPerm.fromCode(grant.getPerm()).map(EmgPlotGrantPerm::isEdit).orElse(false)) {
                return true;
            }
        }
        return false;
    }
}
