package com.ruoyi.emg.collab.ws;

import com.ruoyi.emg.collab.EmgDataSourceContext;
import com.ruoyi.emg.collab.EmgPresenceRegistry;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.collab.EmgRoomSeqService;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgMemberPerm;
import com.ruoyi.emg.domain.enums.EmgRoomStatus;
import com.ruoyi.emg.mapper.EmgPlotMapper;
import com.ruoyi.emg.mapper.EmgRoomMemberMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ROOM_STATE 载荷实现。
 *
 * <p>依据：详设 V1.0 §3.3 代码 3-3。字段与示例保持一致，另补 userId/userName/deptName
 * 三个成员字段：示例里只给了 userId/perm/online，但成员面板要按姓名渲染，
 * 让前端为每个成员再发一次查询是明显的浪费。</p>
 *
 * <p><b>plotCount 的口径</b>：B0 阶段恒为 0（还没有标绘域），P3 接入后改为真实计数。
 * 计数走 emg_plot 的 (room_id, deleted) 索引，单房间 ≤5000 行，代价可忽略；
 * 但这里<b>不做可见性过滤</b>——ROOM_STATE 是房间级摘要，图形级权限只影响 E301 列表与
 * 受限图形的实时消息，若摘要里按席位过滤，会让同一房间不同席位看到不同的「图形总数」，
 * 反而无法判断是否有图形被隐藏。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgRoomStateProviderImpl implements EmgRoomStateProvider {

    private final EmgRoomLookup roomLookup;
    private final EmgRoomMemberMapper memberMapper;
    private final EmgPlotMapper plotMapper;
    private final EmgPresenceRegistry presenceRegistry;
    private final EmgRoomSeqService seqService;

    /**
     * 构造提供者。
     *
     * @param roomLookup       房间读取原语
     * @param memberMapper     成员 Mapper
     * @param plotMapper       图形 Mapper（图形计数）
     * @param presenceRegistry 在线注册表
     * @param seqService       序号服务
     */
    public EmgRoomStateProviderImpl(EmgRoomLookup roomLookup, EmgRoomMemberMapper memberMapper,
                                    EmgPlotMapper plotMapper, EmgPresenceRegistry presenceRegistry,
                                    EmgRoomSeqService seqService) {
        this.roomLookup = roomLookup;
        this.memberMapper = memberMapper;
        this.plotMapper = plotMapper;
        this.presenceRegistry = presenceRegistry;
        this.seqService = seqService;
    }

    /**
     * 生成房间状态载荷。
     *
     * @param roomNo 房间号
     * @param userId 当前连接用户
     * @return 载荷；房间不存在或用户不是成员时返回 null
     */
    @Override
    public Map<String, Object> snapshot(String roomNo, Long userId) {
        EmgRoom room = roomLookup.findRoom(roomNo);
        if (room == null) {
            return null;
        }
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        if (me == null) {
            return null;
        }
        EmgRoomStatus status = EmgRoomStatus.fromCode(room.getStatus()).orElse(EmgRoomStatus.CLOSED);
        List<EmgRoomMember> members = EmgDataSourceContext.runOnSlave(
                () -> memberMapper.selectActiveByRoom(room.getRoomId()));
        List<Map<String, Object>> memberViews = new ArrayList<>(members.size());
        for (EmgRoomMember member : members) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("userId", member.getUserId());
            view.put("userName", member.getUserName());
            view.put("deptName", member.getDeptName());
            view.put("perm", EmgMemberPerm.fromCode(member.getPerm()).orElse(EmgMemberPerm.VIEW).name());
            view.put("online", presenceRegistry.isOnline(roomNo, member.getUserId()));
            memberViews.add(view);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", status.name());
        payload.put("statusLabel", status.getLabel());
        payload.put("plotCount", EmgDataSourceContext.runOnSlave(
                () -> plotMapper.countActiveByRoom(room.getRoomId())));
        payload.put("onlineCount", presenceRegistry.onlineCount(roomNo));
        payload.put("maxSeq", seqService.currentMaxSeq(room.getRoomId()));
        payload.put("perm", EmgMemberPerm.fromCode(me.getPerm()).orElse(EmgMemberPerm.VIEW).name());
        payload.put("members", memberViews);
        return payload;
    }
}