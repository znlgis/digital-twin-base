package com.ruoyi.emg.service.impl;

import com.ruoyi.emg.collab.EmgPresenceRegistry;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.collab.ws.EmgWsSessionRegistry;
import com.ruoyi.emg.domain.dto.EmgEventAppendCmd;
import com.ruoyi.emg.domain.dto.EmgMemberAddDto;
import com.ruoyi.emg.domain.dto.EmgMemberInfo;
import com.ruoyi.emg.domain.dto.EmgMemberKickDto;
import com.ruoyi.emg.domain.dto.EmgMemberPermDto;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgMemberPerm;
import com.ruoyi.emg.domain.enums.EmgMemberStatus;
import com.ruoyi.emg.domain.enums.EmgPlotOpType;
import com.ruoyi.emg.domain.enums.EmgWsMessageType;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgMemberPermVo;
import com.ruoyi.emg.domain.vo.EmgMemberVo;
import com.ruoyi.emg.domain.vo.EmgPresenceVo;
import com.ruoyi.emg.log.EmgRoomEventService;
import com.ruoyi.emg.mapper.EmgRoomMemberMapper;
import com.ruoyi.emg.security.EmgRoomAccessGuard;
import com.ruoyi.emg.service.EmgMemberDirectory;
import com.ruoyi.emg.service.EmgMemberService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 成员服务实现（API-E201—E206）。
 *
 * <p>依据：详设 V1.0 §6.4 表 6-6/6-7 与 §8.3 表 8-3。判权链条固定在
 * {@link EmgRoomAccessGuard}：先确认操作者身份（6008），再确认目标成员存在（6116），
 * 再拒绝「房主改自己」「非房主踢房主」两类越权。</p>
 *
 * <h3>为什么移除与踢出都保留记录</h3>
 * 详设 §5.3 的成员表没有删除语义，§8.3 又有「被移除后重连返回 6009」的分支。
 * 只有保留记录（status=REMOVED）才能区分「从未加入」与「被踢出」，
 * 前者应回 6007、后者回 6009；物理删除后两种场景会合并成同一个错误码，
 * 前端无法给出正确提示（「你不在房间中」vs「你已被移出」）。</p>
 *
 * <h3>为什么权限变更要返回 effectSeq</h3>
 * 前端靠序号判断「我收到的是不是最新权限」（§7.3 序号处理规则）。
 * 返回本次变更在房间事件流中的序号后，客户端可以丢弃早于该序号的消息，
 * 避免「降权后又收到旧的高权限广播」导致只读态反复切换。</p>
 *
 * <p><b>数据源</b>：本类不标 {@code @DataSource}，由入口层（Controller / WebSocket）切换，
 * 理由见 {@code EmgRoomServiceImpl} 的类注释——嵌套切面会清空外层上下文。</p>
 *
 * @author 项目实施组
 */
@Service
public class EmgMemberServiceImpl implements EmgMemberService {

    private static final Logger log = LoggerFactory.getLogger(EmgMemberServiceImpl.class);

    /** 单次添加成员上限，与 6018 边界一致 */
    private static final int MAX_ADD_BATCH = 200;

    private final EmgRoomMemberMapper memberMapper;
    private final EmgRoomLookup roomLookup;
    private final EmgRoomAccessGuard accessGuard;
    private final EmgRoomEventService eventService;
    private final EmgPresenceRegistry presenceRegistry;
    private final EmgWsSessionRegistry sessionRegistry;
    private final EmgMemberDirectory memberDirectory;

    /**
     * 构造成员服务。
     *
     * @param memberMapper     成员 Mapper
     * @param roomLookup       房间读取原语
     * @param accessGuard      准入守卫
     * @param eventService     事件服务
     * @param presenceRegistry 在线注册表
     * @param sessionRegistry  会话注册表（移除时断连）
     * @param memberDirectory  成员目录
     */
    public EmgMemberServiceImpl(EmgRoomMemberMapper memberMapper, EmgRoomLookup roomLookup,
                                EmgRoomAccessGuard accessGuard, EmgRoomEventService eventService,
                                EmgPresenceRegistry presenceRegistry, EmgWsSessionRegistry sessionRegistry,
                                EmgMemberDirectory memberDirectory) {
        this.memberMapper = memberMapper;
        this.roomLookup = roomLookup;
        this.accessGuard = accessGuard;
        this.eventService = eventService;
        this.presenceRegistry = presenceRegistry;
        this.sessionRegistry = sessionRegistry;
        this.memberDirectory = memberDirectory;
    }

    /**
     * 成员列表（E201）。
     *
     * @param roomNo 房间号
     * @param userId 当前用户
     * @return 成员列表
     * @throws EmgBizException 房间不存在抛 6111；非成员抛 6007；已被移除抛 6009
     */
    @Override
    public List<EmgMemberVo> list(String roomNo, Long userId) {
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireReadable(room, me);
        List<EmgRoomMember> members = memberMapper.selectActiveByRoom(room.getRoomId());
        List<EmgMemberVo> result = new ArrayList<>(members.size());
        for (EmgRoomMember member : members) {
            EmgMemberPerm perm = EmgMemberPerm.fromCode(member.getPerm()).orElse(EmgMemberPerm.VIEW);
            boolean online = presenceRegistry.isOnline(roomNo, member.getUserId());
            result.add(new EmgMemberVo(member.getMemberId(), member.getUserId(), member.getUserName(),
                    member.getDeptId(), member.getDeptName(), perm.name(), perm.getLabel(),
                    online, member.getLastActiveTime(), member.getStatus()));
        }
        return List.copyOf(result);
    }

    /**
     * 批量添加成员（E202）。
     *
     * @param roomNo 房间号
     * @param dto    入参
     * @param userId 当前用户
     * @return 实际新增数量
     * @throws EmgBizException 权限不足抛 6008；满员抛 6006；批量越界抛 6018；权限值非法抛 6101
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int add(String roomNo, EmgMemberAddDto dto, Long userId) {
        if (dto == null || dto.userIds() == null || dto.userIds().isEmpty()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "用户列表不能为空");
        }
        if (dto.userIds().size() > MAX_ADD_BATCH) {
            throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE,
                    "单次添加成员不得超过 " + MAX_ADD_BATCH + " 个");
        }
        EmgMemberPerm perm = EmgMemberPerm.fromCode(dto.perm())
                .orElseThrow(() -> new EmgBizException(EmgErrorCode.PARAM_INVALID, "权限取值非法：" + dto.perm()));
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireWritable(room, me);
        accessGuard.requireOwnerOrPerm(room, me, userId, EmgMemberPerm.EDIT);

        int activeCount = memberMapper.countActiveByRoom(room.getRoomId());
        int created = 0;
        for (Long targetUserId : dto.userIds()) {
            if (targetUserId == null) {
                continue;
            }
            EmgRoomMember existing = roomLookup.findMember(room.getRoomId(), targetUserId);
            if (existing != null && EmgMemberStatus.ACTIVE.name().equals(existing.getStatus())) {
                continue;
            }
            if (activeCount + created >= room.getMaxMembers()) {
                throw new EmgBizException(EmgErrorCode.ROOM_MEMBER_FULL,
                        "房间成员已达上限 " + room.getMaxMembers() + "，无法继续添加");
            }
            EmgMemberInfo info = memberDirectory.lookup(targetUserId);
            String displayName = info != null && info.userName() != null && !info.userName().isBlank()
                    ? info.userName() : "用户" + targetUserId;
            if (existing != null) {
                memberMapper.updateStatus(room.getRoomId(), targetUserId, EmgMemberStatus.ACTIVE.name());
                memberMapper.updatePerm(room.getRoomId(), targetUserId, perm.name(), OffsetDateTime.now());
            } else {
                EmgRoomMember member = new EmgRoomMember();
                member.setRoomId(room.getRoomId());
                member.setUserId(targetUserId);
                member.setUserName(displayName);
                member.setDeptId(info == null ? null : info.deptId());
                member.setDeptName(info == null ? null : info.deptName());
                member.setPerm(perm.name());
                member.setOnline(false);
                member.setStatus(EmgMemberStatus.ACTIVE.name());
                try {
                    memberMapper.insert(member);
                } catch (DuplicateKeyException e) {
                    log.debug("并发加人命中唯一约束，跳过：roomNo={}, userId={}", roomNo, targetUserId);
                    continue;
                }
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("userId", targetUserId);
            payload.put("userName", displayName);
            payload.put("perm", perm.name());
            eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), null,
                    EmgPlotOpType.CREATE, userId, null, null, null, EmgWsMessageType.MEMBER_JOIN, payload));
            created++;
        }
        log.info("批量添加成员完成：roomNo={}, created={}, operator={}", roomNo, created, userId);
        return created;
    }

    /**
     * 调整成员权限（E203）。
     *
     * @param roomNo       房间号
     * @param targetUserId 目标用户
     * @param dto          入参
     * @param userId       当前用户
     * @return 新权限与生效序号
     * @throws EmgBizException 权限不足抛 6008；成员不存在抛 6116；权限值非法抛 6101
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgMemberPermVo changePerm(String roomNo, Long targetUserId, EmgMemberPermDto dto, Long userId) {
        EmgMemberPerm perm = EmgMemberPerm.fromCode(dto == null ? null : dto.perm())
                .orElseThrow(() -> new EmgBizException(EmgErrorCode.PARAM_INVALID, "权限取值非法"));
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireWritable(room, me);
        accessGuard.requireOwnerOrPerm(room, me, userId, EmgMemberPerm.EDIT);

        EmgRoomMember target = roomLookup.findMember(room.getRoomId(), targetUserId);
        accessGuard.requireActiveMember(target);
        if (accessGuard.isOwner(room, targetUserId)) {
            throw new EmgBizException(EmgErrorCode.PERMISSION_DENIED, "不可调整房主权限");
        }
        if (targetUserId.equals(userId) && !accessGuard.isOwner(room, userId)) {
            throw new EmgBizException(EmgErrorCode.PERMISSION_DENIED, "不可自行调整权限");
        }
        String before = target.getPerm();
        memberMapper.updatePerm(room.getRoomId(), targetUserId, perm.name(), OffsetDateTime.now());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("userId", targetUserId);
        payload.put("userName", target.getUserName());
        payload.put("beforePerm", before);
        payload.put("perm", perm.name());
        long seq = eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), null,
                EmgPlotOpType.PERM, userId, null, null, null, EmgWsMessageType.MEMBER_PERM, payload));
        log.info("成员权限已调整：roomNo={}, target={}, {}→{}, seq={}", roomNo, targetUserId, before, perm, seq);
        return new EmgMemberPermVo(targetUserId, perm.name(), seq);
    }

    /**
     * 移除成员（E204）。
     *
     * @param roomNo       房间号
     * @param targetUserId 目标用户
     * @param userId       当前用户
     * @throws EmgBizException 权限不足抛 6008；成员不存在抛 6116；目标为房主抛 6008
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void remove(String roomNo, Long targetUserId, Long userId) {
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireWritable(room, me);
        accessGuard.requireOwnerOrPerm(room, me, userId, EmgMemberPerm.EDIT);
        detachMember(room, targetUserId, userId, "REMOVED", null);
    }

    /**
     * 踢出成员（E205）。
     *
     * @param roomNo       房间号
     * @param targetUserId 目标用户
     * @param dto          入参（含原因）
     * @param userId       当前用户
     * @throws EmgBizException 权限不足抛 6008；成员不存在抛 6116；目标为房主抛 6008
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void kick(String roomNo, Long targetUserId, EmgMemberKickDto dto, Long userId) {
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireWritable(room, me);
        accessGuard.requireOwnerOrPerm(room, me, userId, EmgMemberPerm.EDIT);
        String reason = dto == null || dto.reason() == null || dto.reason().isBlank()
                ? "被房主移出房间" : dto.reason().trim();
        detachMember(room, targetUserId, userId, "REMOVED", reason);
        log.info("成员已被踢出：roomNo={}, target={}, operator={}, reason={}", roomNo, targetUserId, userId, reason);
    }

    /**
     * 在线状态（E206）。
     *
     * @param roomNo 房间号
     * @param userId 当前用户
     * @return 在线人数与游标
     * @throws EmgBizException 房间不存在抛 6111；非成员抛 6007；已被移除抛 6009
     */
    @Override
    public EmgPresenceVo presence(String roomNo, Long userId) {
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireReadable(room, me);
        return new EmgPresenceVo(presenceRegistry.onlineCount(roomNo), presenceRegistry.cursors(roomNo));
    }

    /**
     * 把成员置为非 ACTIVE、写留痕、广播并断开连接。
     *
     * <p>移除与踢出共用本方法，差别只在外层是否强制要求原因：两条路径的副作用
     * （状态、留痕、广播、断连）必须完全一致，分两份实现迟早会漏掉其中一步。</p>
     *
     * @param room         房间
     * @param targetUserId 目标用户
     * @param operatorId   操作人
     * @param status       目标状态（REMOVED/QUIT）
     * @param reason       原因，可空
     * @throws EmgBizException 成员不存在抛 6116；目标为房主抛 6008
     */
    private void detachMember(EmgRoom room, Long targetUserId, Long operatorId, String status, String reason) {
        if (targetUserId == null) {
            throw new EmgBizException(EmgErrorCode.GRANT_NOT_FOUND, "成员记录不存在");
        }
        EmgRoomMember target = roomLookup.findMember(room.getRoomId(), targetUserId);
        accessGuard.requireActiveMember(target);
        if (accessGuard.isOwner(room, targetUserId)) {
            throw new EmgBizException(EmgErrorCode.PERMISSION_DENIED, "不可移除房主");
        }
        memberMapper.updateStatus(room.getRoomId(), targetUserId, status);
        memberMapper.updateOnline(room.getRoomId(), targetUserId, false, OffsetDateTime.now());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("userId", targetUserId);
        payload.put("userName", target.getUserName());
        payload.put("reason", reason);
        eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), null,
                EmgPlotOpType.DELETE, operatorId, null, null, null, EmgWsMessageType.MEMBER_LEAVE, payload));

        // 先广播再断连：让被移除方收到 MEMBER_LEAVE 后再断，前端才能提示「你已被移出」
        sessionRegistry.closeUser(room.getRoomNo(), targetUserId, reason == null ? "removed" : reason);
        presenceRegistry.offline(room.getRoomNo(), targetUserId);
    }
}
