package com.ruoyi.emg.plot;

import com.ruoyi.emg.collab.EmgDataSourceContext;
import com.ruoyi.emg.domain.entity.EmgPlot;
import com.ruoyi.emg.domain.entity.EmgPlotPerm;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgPlotGrantTarget;
import com.ruoyi.emg.domain.enums.EmgPlotPermScope;
import com.ruoyi.emg.mapper.EmgRoomMemberMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 受限图形的实时消息受众解析（验收项 ACB-08）。
 *
 * <h3>为什么需要「受众」这层</h3>
 * ACB-08 要求「单图形设为仅某部门可见后，其他部门成员在列表与消息中均不出现该图形」。
 * 列表侧由分页 SQL 的可见性谓词保证；消息侧若仍用房间级广播，
 * 受限图形的几何会随 PLOT_ADD 发给所有在线席位，消息口径与列表口径就分叉了。
 * {@code EmgRoomBroadcaster} 增加带受众的重载后，事件仍走唯一入口
 * （{@code EmgRoomEventService#append}），只是投递范围收窄到有权查看的席位。</p>
 *
 * <h3>为什么受众是「用户 ID 集合」而不是「排除集合」</h3>
 * 会议现场会临时移除/新增成员，排除集合会在成员变动后立刻过期；
 * 正列举每次按当前 ACTIVE 成员重算，天然跟随成员表。代价是每次受限广播多一次
 * 成员列表查询（单房间 ≤50 行，命中 (room_id,status) 索引）。</p>
 *
 * <h3>为什么 PUBLIC 返回 null 而不是全集</h3>
 * null 表示「无需过滤」，由广播器直接走房间广播路径，避免为每个 PUBLIC 图形
 * 都构造一次 50 元素的集合。这也是广播器重载的语义约定。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgPlotAudienceResolver {

    private final EmgRoomMemberMapper memberMapper;

    /**
     * 构造受众解析器。
     *
     * @param memberMapper 成员 Mapper（读取当前在线/在册成员快照）
     */
    public EmgPlotAudienceResolver(EmgRoomMemberMapper memberMapper) {
        this.memberMapper = memberMapper;
    }

    /**
     * 计算单个图形的受众。
     *
     * @param room   房间
     * @param plot   图形
     * @param grants 图形授权列表
     * @return null 表示全员可见（PUBLIC）；否则为可见用户 ID 集合（可能为空集）
     */
    public Set<Long> audience(EmgRoom room, EmgPlot plot, List<EmgPlotPerm> grants) {
        if (plot == null) {
            return Collections.emptySet();
        }
        if (EmgPlotPermScope.fromCode(plot.getPermScope()).orElse(EmgPlotPermScope.PUBLIC)
                == EmgPlotPermScope.PUBLIC) {
            return null;
        }
        Set<Long> audience = new LinkedHashSet<>();
        if (plot.getCreatedBy() != null) {
            audience.add(plot.getCreatedBy());
        }
        if (room.getOwnerId() != null) {
            audience.add(room.getOwnerId());
        }
        for (EmgRoomMember member : activeMembers(room.getRoomId())) {
            if (member.getUserId() == null) {
                continue;
            }
            if (matchesGrant(grants, member.getUserId(), member.getDeptId())) {
                audience.add(member.getUserId());
            }
        }
        return Collections.unmodifiableSet(audience);
    }

    /**
     * 计算一批图形的并集受众（批量层级、批量授权、批量导入使用）。
     *
     * @param room        房间
     * @param plots       图形列表
     * @param grantsByPlot 图形 UUID → 授权列表
     * @return null 表示其中任一图形为 PUBLIC（必须全员广播）；否则为并集
     */
    public Set<Long> unionAudience(EmgRoom room, List<EmgPlot> plots, Map<UUID, List<EmgPlotPerm>> grantsByPlot) {
        if (plots == null || plots.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> union = new LinkedHashSet<>();
        for (EmgPlot plot : plots) {
            List<EmgPlotPerm> grants = grantsByPlot == null ? null : grantsByPlot.get(plot.getPlotId());
            Set<Long> single = audience(room, plot, grants);
            if (single == null) {
                // 任一图形全员可见 → 整条消息对全员有意义（载荷里不含受限图形的内容时也安全）
                return null;
            }
            union.addAll(single);
        }
        return Collections.unmodifiableSet(union);
    }

    /**
     * 合并两个受众集合（授权变更使用：变更前后都通知，被撤销方才能清理本地副本）。
     *
     * @param first  第一组，null 表示全员
     * @param second 第二组，null 表示全员
     * @return null 表示全员；否则并集
     */
    public Set<Long> merge(Set<Long> first, Set<Long> second) {
        if (first == null || second == null) {
            return null;
        }
        Set<Long> merged = new HashSet<>(first);
        merged.addAll(second);
        return Collections.unmodifiableSet(merged);
    }

    /**
     * 读取房间内 ACTIVE 成员。
     *
     * @param roomId 房间 ID
     * @return 成员列表
     */
    private List<EmgRoomMember> activeMembers(Long roomId) {
        List<EmgRoomMember> members = EmgDataSourceContext.runOnSlave(
                () -> memberMapper.selectActiveByRoom(roomId));
        return members == null ? new ArrayList<>() : members;
    }

    /**
     * 授权列表是否命中指定用户/部门。
     *
     * @param grants 授权列表
     * @param userId 用户 ID
     * @param deptId 部门 ID
     * @return 命中返回 true
     */
    private boolean matchesGrant(List<EmgPlotPerm> grants, Long userId, Long deptId) {
        if (grants == null || grants.isEmpty()) {
            return false;
        }
        for (EmgPlotPerm grant : grants) {
            if (grant == null || grant.getTargetId() == null) {
                continue;
            }
            EmgPlotGrantTarget target = EmgPlotGrantTarget.fromCode(grant.getTargetType()).orElse(null);
            if (target == EmgPlotGrantTarget.USER && grant.getTargetId().equals(userId)) {
                return true;
            }
            if (target == EmgPlotGrantTarget.DEPT && deptId != null && grant.getTargetId().equals(deptId)) {
                return true;
            }
        }
        return false;
    }
}
