package com.ruoyi.emg.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgPresenceRegistry;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.collab.EmgRoomNoGenerator;
import com.ruoyi.emg.collab.EmgRoomSeqService;
import com.ruoyi.emg.collab.ws.EmgWsSessionRegistry;
import com.ruoyi.emg.domain.dto.EmgEventAppendCmd;
import com.ruoyi.emg.domain.dto.EmgMemberInfo;
import com.ruoyi.emg.domain.dto.EmgRoomCreateDto;
import com.ruoyi.emg.domain.dto.EmgRoomInviteDto;
import com.ruoyi.emg.domain.dto.EmgRoomJoinDto;
import com.ruoyi.emg.domain.dto.EmgRoomUpdateDto;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomInvite;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgInviteStatus;
import com.ruoyi.emg.domain.enums.EmgInviteTargetType;
import com.ruoyi.emg.domain.enums.EmgMemberPerm;
import com.ruoyi.emg.domain.enums.EmgMemberStatus;
import com.ruoyi.emg.domain.enums.EmgPlotOpType;
import com.ruoyi.emg.domain.enums.EmgRoomStatus;
import com.ruoyi.emg.domain.enums.EmgWsMessageType;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgRoomCreateVo;
import com.ruoyi.emg.domain.vo.EmgRoomDetailVo;
import com.ruoyi.emg.domain.vo.EmgRoomJoinVo;
import com.ruoyi.emg.domain.vo.EmgRoomPageVo;
import com.ruoyi.emg.domain.vo.EmgRoomRowVo;
import com.ruoyi.emg.log.EmgRoomEventService;
import com.ruoyi.emg.mapper.EmgRoomInviteMapper;
import com.ruoyi.emg.mapper.EmgRoomMapper;
import com.ruoyi.emg.mapper.EmgRoomMemberMapper;
import com.ruoyi.emg.security.EmgPasswordAttemptGuard;
import com.ruoyi.emg.security.EmgRoomAccessGuard;
import com.ruoyi.emg.security.EmgRoomPasswordEncoder;
import com.ruoyi.emg.service.EmgMemberDirectory;
import com.ruoyi.emg.service.EmgRoomService;
import com.ruoyi.emg.service.spi.EmgBookmarkSpiAdapter;
import com.ruoyi.gis.spi.dto.BookmarkCmd;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 会话服务实现（API-E101—E108）。
 *
 * <p>依据：详设 V1.0 §6.3 表 6-3/6-4/6-5、§8.1 状态机、§8.2 建房时序。
 * 所有方法经 slave（PostgreSQL）数据源访问 emg schema，写方法在事务内完成。</p>
 *
 * <h3>状态口径（与详设 §8.1 的一处取舍）</h3>
 * 详设 §8.1 的状态表把「创建房间」直接指向 OPEN；B0 任务书给出的允许迁移是
 * 「待开启→进行中→已关闭」与「待开启→已过期」，且 §14.2 的 emg_room_status 字典
 * 第一档就是「待开启」。若建房直接置 OPEN，「待开启→进行中」这条边永远不会发生。
 * 因此本实现取：<b>建房 = PENDING（待开启），首位成员加入 = OPEN（进行中）</b>。
 * 这样到期、关闭、扩容都与详设一致，只把「创建即开启」改为「加入即开启」，
 * 且 PENDING 房间允许加入（否则房间永远开不起来）。</p>
 *
 * <h3>过期为什么不依赖定时任务</h3>
 * 读路径与加入路径都会调用 {@link EmgRoomLookup#requireRoom} 做惰性过期，
 * 列表 SQL 也用 CASE 直接算出生效状态；定时扫描（P5）只是加速手段，
 * 不再是正确性的前提。</h3>
 *
 * <h3>口令校验顺序</h3>
 * 先查锁（6005）→ 再比口令（6004）→ 成功清零。先查锁可以避免「锁定期间继续比对口令」
 * 被用来做离线爆破的时序探测。</p>
 *
 * <h3>为什么本类不标 {@code @DataSource}</h3>
 * 平台的切面在方法退出时无条件清空数据源上下文，不恢复外层值。业务里
 * 「房间服务 → 事件服务 → 序号/读取原语」是多层嵌套，若每层都标注解，
 * 内层返回时会把外层建立的数据源上下文清掉，外层后续的 mapper 调用就会落回
 * master（MySQL），而 emg 表在 PostgreSQL 上——表现为随机的「表不存在」。
 * 因此数据源只在<b>入口层</b>（Controller、WebSocket 处理器与握手校验、状态提供者）
 * 声明一次，服务层与内部组件一律继承上下文。新增入口（如 P5 定时任务）时，
 * 必须同样在入口处声明数据源，或使用 {@code EmgDataSourceContext} 显式包裹。</p>
 *
 * @author 项目实施组
 */
@Service
public class EmgRoomServiceImpl implements EmgRoomService {

    private static final Logger log = LoggerFactory.getLogger(EmgRoomServiceImpl.class);

    /** 房间号冲突时的最大重试次数 */
    private static final int MAX_ROOM_NO_RETRY = 3;

    /** 单页上限，与详设 §6.1 分页约定一致 */
    private static final int MAX_PAGE_SIZE = 200;

    /** 单次邀请上限，与 6018 错误码边界一致 */
    private static final int MAX_INVITE_BATCH = 200;

    /** 邀请令牌字节数 */
    private static final int INVITE_TOKEN_BYTES = 16;

    private final EmgRoomMapper roomMapper;
    private final EmgRoomMemberMapper memberMapper;
    private final EmgRoomInviteMapper inviteMapper;
    private final EmgRoomLookup roomLookup;
    private final EmgRoomNoGenerator roomNoGenerator;
    private final EmgRoomAccessGuard accessGuard;
    private final EmgRoomPasswordEncoder passwordEncoder;
    private final EmgPasswordAttemptGuard attemptGuard;
    private final EmgRoomEventService eventService;
    private final EmgRoomSeqService seqService;
    private final EmgPresenceRegistry presenceRegistry;
    private final EmgBookmarkSpiAdapter bookmarkSpiAdapter;
    private final EmgMemberDirectory memberDirectory;
    private final EmgWsSessionRegistry sessionRegistry;
    private final ObjectMapper objectMapper;

    /** 默认有效期（小时），上限同时作为 E101 的校验边界 */
    private final int defaultExpireHours;
    private final int expireMaxHours;
    private final int defaultMaxMembers;
    private final String wsUrlTemplate;

    /**
     * 构造会话服务。
     *
     * @param roomMapper          房间 Mapper
     * @param memberMapper        成员 Mapper
     * @param inviteMapper        邀请 Mapper
     * @param roomLookup          房间读取原语
     * @param roomNoGenerator     房间号生成器
     * @param accessGuard         准入守卫
     * @param passwordEncoder     口令哈希器
     * @param attemptGuard        口令失败守卫
     * @param eventService        事件服务
     * @param seqService          序号服务
     * @param presenceRegistry    在线注册表
     * @param bookmarkSpiAdapter  视图快照适配器
     * @param memberDirectory     成员目录
     * @param sessionRegistry     会话注册表（关房时断连）
     * @param objectMapper        JSON 序列化器
     * @param defaultExpireHours  默认有效期小时数
     * @param expireMaxHours      有效期上限小时数
     * @param defaultMaxMembers   默认成员上限
     * @param wsUrlTemplate       实时通道地址模板
     */
    public EmgRoomServiceImpl(EmgRoomMapper roomMapper, EmgRoomMemberMapper memberMapper,
                              EmgRoomInviteMapper inviteMapper, EmgRoomLookup roomLookup,
                              EmgRoomNoGenerator roomNoGenerator, EmgRoomAccessGuard accessGuard,
                              EmgRoomPasswordEncoder passwordEncoder, EmgPasswordAttemptGuard attemptGuard,
                              EmgRoomEventService eventService, EmgRoomSeqService seqService,
                              EmgPresenceRegistry presenceRegistry, EmgBookmarkSpiAdapter bookmarkSpiAdapter,
                              EmgMemberDirectory memberDirectory, EmgWsSessionRegistry sessionRegistry,
                              ObjectMapper objectMapper,
                              @Value("${emg.room.default-expire-hours:24}") int defaultExpireHours,
                              @Value("${emg.room.expire-max-hours:24}") int expireMaxHours,
                              @Value("${emg.room.max-members:50}") int defaultMaxMembers,
                              @Value("${emg.ws.path:/ws/emg/room/}") String wsUrlTemplate) {
        this.roomMapper = roomMapper;
        this.memberMapper = memberMapper;
        this.inviteMapper = inviteMapper;
        this.roomLookup = roomLookup;
        this.roomNoGenerator = roomNoGenerator;
        this.accessGuard = accessGuard;
        this.passwordEncoder = passwordEncoder;
        this.attemptGuard = attemptGuard;
        this.eventService = eventService;
        this.seqService = seqService;
        this.presenceRegistry = presenceRegistry;
        this.bookmarkSpiAdapter = bookmarkSpiAdapter;
        this.memberDirectory = memberDirectory;
        this.sessionRegistry = sessionRegistry;
        this.objectMapper = objectMapper;
        this.defaultExpireHours = defaultExpireHours;
        this.expireMaxHours = expireMaxHours;
        this.defaultMaxMembers = defaultMaxMembers;
        this.wsUrlTemplate = wsUrlTemplate;
    }

    /**
     * 创建房间（E101）。
     *
     * @param dto      建房入参
     * @param userId   房主用户 ID
     * @param username 房主登录名
     * @param deptId   房主部门 ID
     * @return 房间号、主键与到期时间
     * @throws EmgBizException 参数非法抛 6101；房间号冲突抛 6104
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgRoomCreateVo create(EmgRoomCreateDto dto, Long userId, String username, Long deptId) {
        if (dto == null || userId == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID);
        }
        String eventName = trimToNull(dto.eventName());
        if (eventName == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "事件名称不能为空");
        }
        String eventType = com.ruoyi.emg.domain.enums.EmgEventType.normalizeCode(dto.eventType())
                .orElseThrow(() -> new EmgBizException(EmgErrorCode.PARAM_INVALID, "事件类型不合法"));
        int expireHours = dto.expireHours() == null ? defaultExpireHours : dto.expireHours();
        int maxHours = Math.min(expireMaxHours, 24);
        if (expireHours < 1 || expireHours > maxHours) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "有效期须为 1—" + maxHours + " 小时");
        }
        int maxMembers = dto.maxMembers() == null ? defaultMaxMembers : dto.maxMembers();
        if (maxMembers < 2 || maxMembers > 50) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "成员上限须为 2—50");
        }
        String mapViewJson = toJson(dto.mapView());
        if (dto.mapView() != null) {
            requireViewCenterAndZoom(dto.mapView());
        }

        EmgRoom room = new EmgRoom();
        room.setEventName(eventName);
        room.setEventType(eventType);
        if (dto.password() != null && !dto.password().isBlank()) {
            EmgRoomPasswordEncoder.PasswordHash hash = passwordEncoder.encode(dto.password());
            room.setPasswordHash(hash.hash());
            room.setPasswordSalt(hash.salt());
        }
        room.setExpireAt(OffsetDateTime.now().plus(expireHours, ChronoUnit.HOURS));
        room.setStatus(EmgRoomStatus.PENDING.name());
        room.setTemplateId(dto.templateId());
        room.setMapView(mapViewJson);
        room.setMaxMembers(maxMembers);
        room.setOwnerId(userId);
        room.setDeptId(deptId);
        room.setCreateBy(username);

        insertWithRoomNoRetry(room, eventType);

        // 房主本身也是席位：权限 EDIT，保证成员列表里能看到房主
        EmgRoomMember owner = new EmgRoomMember();
        owner.setRoomId(room.getRoomId());
        owner.setUserId(userId);
        owner.setUserName(resolveUserName(userId, username));
        owner.setDeptId(deptId);
        owner.setDeptName(resolveDeptName(userId));
        owner.setPerm(EmgMemberPerm.EDIT.name());
        owner.setOnline(false);
        owner.setStatus(EmgMemberStatus.ACTIVE.name());
        memberMapper.insert(owner);

        // SPI-06 保存初始视图：失败只登记待补偿并退化为默认视图（§8.2 表 8-2 第 6 步）
        saveInitialView(room, dto.mapView(), userId);

        log.info("房间创建成功：roomNo={}, ownerId={}, eventType={}", room.getRoomNo(), userId, eventType);
        return new EmgRoomCreateVo(room.getRoomId(), room.getRoomNo(), room.getStatus(), room.getExpireAt());
    }

    /**
     * 查询房间详情（E102）。
     *
     * @param roomNo 房间号
     * @param userId 当前用户
     * @return 详情
     * @throws EmgBizException 房间不存在抛 6111；非成员抛 6007；已被移除抛 6009
     */
    @Override
    public EmgRoomDetailVo detail(String roomNo, Long userId) {
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomMember member = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireReadable(room, member);
        int memberCount = memberMapper.countActiveByRoom(room.getRoomId());
        EmgRoomStatus status = EmgRoomStatus.fromCode(room.getStatus()).orElse(EmgRoomStatus.CLOSED);
        Map<String, Object> view = fromJson(room.getMapView());
        return new EmgRoomDetailVo(room.getRoomNo(), room.getEventName(), room.getEventType(),
                room.getStatus(), status.getLabel(), room.getExpireAt(), room.getOwnerId(),
                room.getMaxMembers(), room.getTemplateId(), view, room.getCreateTime(), memberCount,
                member == null ? null : member.getPerm());
    }

    /**
     * 修改房间（E103）。
     *
     * @param roomNo 房间号
     * @param dto    修改入参
     * @param userId 当前用户
     * @throws EmgBizException 房间不存在抛 6111；权限不足抛 6008；状态不允许抛 6002/6003/6026
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(String roomNo, EmgRoomUpdateDto dto, Long userId) {
        if (dto == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID);
        }
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomMember member = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireWritable(room, member);
        accessGuard.requireOwnerOrPerm(room, member, userId, EmgMemberPerm.EDIT);

        EmgRoom patch = new EmgRoom();
        patch.setRoomId(room.getRoomId());
        if (dto.eventName() != null) {
            String eventName = trimToNull(dto.eventName());
            if (eventName == null) {
                throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "事件名称不能为空");
            }
            patch.setEventName(eventName);
        }
        if (dto.templateId() != null) {
            patch.setTemplateId(dto.templateId());
        }
        if (dto.maxMembers() != null) {
            int current = memberMapper.countActiveByRoom(room.getRoomId());
            if (dto.maxMembers() < current) {
                throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE,
                        "成员上限不得小于当前成员数 " + current);
            }
            patch.setMaxMembers(dto.maxMembers());
        }
        if (dto.expireHours() != null) {
            int maxHours = Math.min(expireMaxHours, 24);
            if (dto.expireHours() < 1 || dto.expireHours() > maxHours) {
                throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "有效期须为 1—" + maxHours + " 小时");
            }
            patch.setExpireAt(OffsetDateTime.now().plus(dto.expireHours(), ChronoUnit.HOURS));
        }
        if (dto.mapView() != null) {
            requireViewCenterAndZoom(dto.mapView());
            patch.setMapView(toJson(dto.mapView()));
        }
        roomMapper.updateSelective(patch);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("roomNo", room.getRoomNo());
        payload.put("eventName", patch.getEventName() == null ? room.getEventName() : patch.getEventName());
        payload.put("maxMembers", patch.getMaxMembers() == null ? room.getMaxMembers() : patch.getMaxMembers());
        long seq = eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), null,
                EmgPlotOpType.UPDATE, userId, null, null, null, EmgWsMessageType.ROOM_STATE, payload));
        log.info("房间信息已修改：roomNo={}, seq={}", room.getRoomNo(), seq);
    }

    /**
     * 关闭房间（E104）。
     *
     * @param roomNo 房间号
     * @param userId 当前用户
     * @throws EmgBizException 房间不存在抛 6111；非房主抛 6008；状态不允许抛 6002/6003/6026
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void close(String roomNo, Long userId) {
        EmgRoom room = roomLookup.requireRoom(roomNo);
        accessGuard.requireOwner(room, userId);
        if (!EmgRoomStatus.fromCode(room.getStatus()).map(s -> s.canTransitionTo(EmgRoomStatus.CLOSED))
                .orElse(false)) {
            throw new EmgBizException(EmgErrorCode.ROOM_CLOSED, "房间当前状态不允许关闭：" + room.getStatus());
        }
        roomMapper.updateStatus(room.getRoomId(), EmgRoomStatus.CLOSED.name(), OffsetDateTime.now());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("roomNo", room.getRoomNo());
        payload.put("reason", "房主关闭");
        payload.put("closerId", userId);
        eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), null,
                EmgPlotOpType.UPDATE, userId, null, null, null, EmgWsMessageType.ROOM_CLOSE, payload));

        // 广播与断连放在状态落库之后：先让客户端收到 ROOM_CLOSE 再断开，避免静默断线（§8.1）
        sessionRegistry.closeRoom(room.getRoomNo(), "房主已关闭房间");
        seqService.clear(room.getRoomNo());
        presenceRegistry.clear(room.getRoomNo());
        log.info("房间已关闭：roomNo={}, ownerId={}", room.getRoomNo(), userId);
    }

    /**
     * 加入房间（E105）。
     *
     * @param roomNo   房间号
     * @param dto      加入入参
     * @param userId   当前用户
     * @param username 当前用户姓名
     * @param deptId   当前用户部门 ID
     * @return 权限档、实时通道地址与当前最大序号
     * @throws EmgBizException 房间不存在抛 6111；已关闭/已过期抛 6002/6003；口令错误抛 6004；
     *         锁定抛 6005；满员抛 6006；被移除抛 6009
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgRoomJoinVo join(String roomNo, EmgRoomJoinDto dto, Long userId, String username, Long deptId) {
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomStatus status = EmgRoomStatus.fromCode(room.getStatus())
                .orElseThrow(() -> new EmgBizException(EmgErrorCode.ROOM_CLOSED, "房间状态异常"));
        if (status == EmgRoomStatus.CLOSED) {
            throw new EmgBizException(EmgErrorCode.ROOM_CLOSED);
        }
        if (status == EmgRoomStatus.EXPIRED) {
            throw new EmgBizException(EmgErrorCode.ROOM_EXPIRED);
        }
        if (!status.isJoinable()) {
            throw new EmgBizException(EmgErrorCode.ROOM_CLOSED);
        }

        EmgRoomMember existing = roomLookup.findMember(room.getRoomId(), userId);
        if (existing != null) {
            if (EmgMemberStatus.REMOVED.name().equals(existing.getStatus())) {
                throw new EmgBizException(EmgErrorCode.MEMBER_REMOVED);
            }
            if (EmgMemberStatus.ACTIVE.name().equals(existing.getStatus())) {
                // 重复加入：刷新在线标记并复用既有权限（§8.3 表 8-3）
                memberMapper.updateOnline(room.getRoomId(), userId, true, OffsetDateTime.now());
                if (dto != null && dto.password() != null && room.getPasswordHash() != null) {
                    verifyPassword(room, dto.password(), userId);
                }
                return new EmgRoomJoinVo(room.getRoomNo(), existing.getPerm(),
                        wsUrl(room.getRoomNo()), seqService.currentMaxSeq(room.getRoomId()));
            }
        }

        int current = memberMapper.countActiveByRoom(room.getRoomId());
        if (current >= room.getMaxMembers()) {
            throw new EmgBizException(EmgErrorCode.ROOM_MEMBER_FULL);
        }
        if (room.getPasswordHash() != null) {
            if (dto == null || dto.password() == null || dto.password().isBlank()) {
                throw new EmgBizException(EmgErrorCode.ROOM_PASSWORD_WRONG, "该房间需要口令");
            }
            verifyPassword(room, dto.password(), userId);
        }

        EmgMemberInfo info = memberDirectory.lookup(userId);
        String displayName = info != null && info.userName() != null
                ? info.userName() : resolveUserName(userId, username);
        if (existing != null) {
            // 主动退出后重新加入：复用记录，置回 ACTIVE 并刷新权限为 VIEW
            memberMapper.updateStatus(room.getRoomId(), userId, EmgMemberStatus.ACTIVE.name());
            memberMapper.updatePerm(room.getRoomId(), userId, EmgMemberPerm.VIEW.name(), OffsetDateTime.now());
            memberMapper.updateOnline(room.getRoomId(), userId, true, OffsetDateTime.now());
        } else {
            EmgRoomMember member = new EmgRoomMember();
            member.setRoomId(room.getRoomId());
            member.setUserId(userId);
            member.setUserName(displayName);
            member.setDeptId(info == null ? deptId : info.deptId());
            member.setDeptName(info == null ? null : info.deptName());
            member.setPerm(EmgMemberPerm.VIEW.name());
            member.setOnline(true);
            member.setLastActiveTime(OffsetDateTime.now());
            member.setStatus(EmgMemberStatus.ACTIVE.name());
            try {
                memberMapper.insert(member);
            } catch (DuplicateKeyException e) {
                // 并发重复加入：唯一约束兜底，回读已有记录并刷新在线
                log.debug("并发加入命中唯一约束，复用已有成员记录：roomNo={}, userId={}", roomNo, userId);
                memberMapper.updateOnline(room.getRoomId(), userId, true, OffsetDateTime.now());
            }
        }

        // 首位成员加入把「待开启」推进为「进行中」（见类注释的状态口径）
        if (status == EmgRoomStatus.PENDING) {
            roomMapper.updateStatus(room.getRoomId(), EmgRoomStatus.OPEN.name(), OffsetDateTime.now());
            room.setStatus(EmgRoomStatus.OPEN.name());
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("userId", userId);
        payload.put("userName", displayName);
        payload.put("deptId", info == null ? deptId : info.deptId());
        payload.put("perm", EmgMemberPerm.VIEW.name());
        eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), null,
                EmgPlotOpType.CREATE, userId, displayName, null, null, EmgWsMessageType.MEMBER_JOIN, payload));
        log.info("成员加入房间：roomNo={}, userId={}, roomStatus={}", roomNo, userId, room.getStatus());
        return new EmgRoomJoinVo(room.getRoomNo(), EmgMemberPerm.VIEW.name(),
                wsUrl(room.getRoomNo()), seqService.currentMaxSeq(room.getRoomId()));
    }

    /**
     * 邀请成员（E106）。
     *
     * @param roomNo 房间号
     * @param dto    邀请入参
     * @param userId 当前用户
     * @return 生成的邀请数量
     * @throws EmgBizException 房间不存在抛 6111；权限不足抛 6008；批量越界抛 6018；目标类型非法抛 6101
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int invite(String roomNo, EmgRoomInviteDto dto, Long userId) {
        if (dto == null || dto.targetIds() == null || dto.targetIds().isEmpty()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "邀请对象不能为空");
        }
        if (dto.targetIds().size() > MAX_INVITE_BATCH) {
            throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE,
                    "单次邀请对象不得超过 " + MAX_INVITE_BATCH + " 个");
        }
        EmgInviteTargetType targetType = parseEnum(EmgInviteTargetType.class, dto.targetType());
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomMember member = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireWritable(room, member);
        accessGuard.requireOwnerOrPerm(room, member, userId, EmgMemberPerm.EDIT);

        int created = 0;
        for (Long targetId : dto.targetIds()) {
            if (targetId == null) {
                continue;
            }
            EmgRoomInvite invite = new EmgRoomInvite();
            invite.setRoomId(room.getRoomId());
            invite.setTargetType(targetType.name());
            invite.setTargetId(targetId);
            invite.setToken(randomToken());
            invite.setExpireAt(room.getExpireAt());
            invite.setStatus(EmgInviteStatus.PENDING.name());
            inviteMapper.insert(invite);
            created++;
        }
        log.info("房间邀请已生成：roomNo={}, targetType={}, count={}", roomNo, targetType, created);
        return created;
    }

    /**
     * 我参与的房间分页（E107）。
     *
     * @param keyword  事件名模糊匹配
     * @param status   生效状态过滤
     * @param pageNum  页码
     * @param pageSize 每页条数
     * @param userId   当前用户
     * @return 分页结果
     * @throws EmgBizException 分页参数非法抛 6103
     */
    @Override
    public EmgRoomPageVo page(String keyword, String status, int pageNum, int pageSize, Long userId) {
        if (pageNum < 1 || pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID);
        }
        String statusFilter = null;
        if (status != null && !status.isBlank()) {
            statusFilter = EmgRoomStatus.fromCode(status)
                    .orElseThrow(() -> new EmgBizException(EmgErrorCode.TRANSPORT_PARAM_INVALID,
                            "状态取值非法：" + status))
                    .name();
        }
        int offset = (pageNum - 1) * pageSize;
        List<EmgRoom> rooms = roomMapper.selectMyRoomPage(userId, trimToNull(keyword), statusFilter,
                offset, pageSize);
        long total = roomMapper.countMyRoomPage(userId, trimToNull(keyword), statusFilter);
        List<EmgRoomRowVo> rows = new ArrayList<>(rooms.size());
        Map<Long, String> myPerm = loadMyPerm(rooms, userId);
        for (EmgRoom room : rooms) {
            EmgRoomStatus roomStatus = EmgRoomStatus.fromCode(room.getStatus()).orElse(EmgRoomStatus.CLOSED);
            rows.add(new EmgRoomRowVo(room.getRoomNo(), room.getEventName(), room.getEventType(),
                    roomStatus.name(), roomStatus.getLabel(), room.getExpireAt(), room.getOwnerId(),
                    room.getMaxMembers(), room.getCreateTime(), myPerm.get(room.getRoomId())));
        }
        return new EmgRoomPageVo(List.copyOf(rows), total, pageNum, pageSize);
    }

    /**
     * 逻辑删除房间（E108）。
     *
     * @param roomNo 房间号
     * @param userId 当前用户
     * @throws EmgBizException 房间不存在抛 6111；非房主抛 6008；已归档抛 6026
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(String roomNo, Long userId) {
        EmgRoom room = roomLookup.requireRoom(roomNo);
        accessGuard.requireOwner(room, userId);
        EmgRoomStatus status = EmgRoomStatus.fromCode(room.getStatus()).orElse(EmgRoomStatus.CLOSED);
        if (status == EmgRoomStatus.ARCHIVED) {
            throw new EmgBizException(EmgErrorCode.SCHEME_STATE_ILLEGAL, "已归档房间不可删除");
        }
        roomMapper.markDeleted(room.getRoomId(), OffsetDateTime.now());
        sessionRegistry.closeRoom(room.getRoomNo(), "房间已删除");
        seqService.clear(room.getRoomNo());
        presenceRegistry.clear(room.getRoomNo());
        log.info("房间已逻辑删除：roomNo={}, ownerId={}", roomNo, userId);
    }

    /**
     * 生成邀请令牌。
     *
     * @return 十六进制令牌
     */
    private String randomToken() {
        byte[] bytes = new byte[INVITE_TOKEN_BYTES];
        new SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    /**
     * 校验口令，失败计数并按 6004/6005 拒绝。
     *
     * @param room     房间
     * @param password 明文口令
     * @param userId   用户 ID
     * @throws EmgBizException 锁定抛 6005；口令错误抛 6004
     */
    private void verifyPassword(EmgRoom room, String password, Long userId) {
        String roomNo = room.getRoomNo();
        attemptGuard.checkNotLocked(roomNo, userId);
        if (!passwordEncoder.matches(password, room.getPasswordHash(), room.getPasswordSalt())) {
            int remain = attemptGuard.recordFailure(roomNo, userId);
            throw new EmgBizException(EmgErrorCode.ROOM_PASSWORD_WRONG,
                    remain > 0 ? "口令错误，还可尝试 " + remain + " 次" : "口令错误次数过多，请 5 分钟后再试");
        }
        attemptGuard.recordSuccess(roomNo, userId);
        if (passwordEncoder.needsUpgrade(room.getPasswordSalt())) {
            // 静默升级：本次校验成功后按新迭代次数重算（§14.3 安全类配置）
            EmgRoomPasswordEncoder.PasswordHash upgraded = passwordEncoder.encode(password);
            EmgRoom patch = new EmgRoom();
            patch.setRoomId(room.getRoomId());
            patch.setPasswordHash(upgraded.hash());
            patch.setPasswordSalt(upgraded.salt());
            roomMapper.updatePassword(patch.getRoomId(), upgraded.hash(), upgraded.salt(), OffsetDateTime.now());
        }
    }

    /**
     * 插入房间，房间号冲突时重新生成。
     *
     * @param room      房间实体（会被填入房间号）
     * @param eventType 事件类型编码
     * @throws EmgBizException 连续冲突抛 6104
     */
    private void insertWithRoomNoRetry(EmgRoom room, String eventType) {
        EmgBizException last = null;
        for (int attempt = 1; attempt <= MAX_ROOM_NO_RETRY; attempt++) {
            room.setRoomNo(roomNoGenerator.generate(eventType));
            try {
                roomMapper.insert(room);
                return;
            } catch (DataIntegrityViolationException e) {
                last = new EmgBizException(EmgErrorCode.TRANSPORT_DUPLICATE, "房间号冲突，正在重试", e);
                log.warn("房间号冲突，重试第 {} 次：roomNo={}", attempt, room.getRoomNo());
            }
        }
        throw last == null
                ? new EmgBizException(EmgErrorCode.TRANSPORT_DUPLICATE, "房间号生成失败")
                : last;
    }

    /**
     * 保存初始视图快照（SPI-06），失败只登记待补偿。
     *
     * @param room    房间
     * @param mapView 初始视图
     * @param userId  房主
     */
    private void saveInitialView(EmgRoom room, Map<String, Object> mapView, Long userId) {
        if (mapView == null || mapView.isEmpty()) {
            return;
        }
        try {
            bookmarkSpiAdapter.save(new BookmarkCmd("房间初始视图-" + room.getRoomNo(), toJson(mapView),
                    null, userId));
        } catch (RuntimeException e) {
            // 适配器本身已降级，这里只兜住意外异常，避免影响建房
            log.warn("初始视图快照保存失败，退化为默认视图：roomNo={}", room.getRoomNo(), e);
        }
    }

    /**
     * 批量加载「我在各房间的权限」。
     *
     * @param rooms  房间列表
     * @param userId 用户 ID
     * @return roomId → perm
     */
    private Map<Long, String> loadMyPerm(List<EmgRoom> rooms, Long userId) {
        if (rooms.isEmpty()) {
            return Map.of();
        }
        List<Long> roomIds = new ArrayList<>(rooms.size());
        for (EmgRoom room : rooms) {
            roomIds.add(room.getRoomId());
        }
        List<EmgRoomMember> members = memberMapper.selectByRoomsAndUser(roomIds, userId);
        Map<Long, String> result = new HashMap<>(members.size());
        for (EmgRoomMember member : members) {
            result.put(member.getRoomId(), member.getPerm());
        }
        return result;
    }

    /**
     * 校验视图对象必须含 center 与 zoom（详设 §6.3 表 6-4）。
     *
     * @param mapView 视图对象
     * @throws EmgBizException 缺失抛 6101
     */
    private void requireViewCenterAndZoom(Map<String, Object> mapView) {
        Object center = mapView.get("center");
        Object zoom = mapView.get("zoom");
        if (center == null || zoom == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "初始视图必须包含 center 与 zoom");
        }
    }

    /**
     * 序列化 JSON。
     *
     * @param value 对象
     * @return JSON 字符串；null 返回 null
     * @throws EmgBizException 序列化失败抛 6119
     */
    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new EmgBizException(EmgErrorCode.SNAPSHOT_OR_TEMPLATE_FAILED, "视图 JSON 序列化失败", e);
        }
    }

    /**
     * 反序列化 JSON 对象。
     *
     * @param json JSON 字符串
     * @return Map；空或非法返回 null
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (JsonProcessingException e) {
            log.warn("视图 JSON 解析失败，按空处理：{}", e.getMessage());
            return null;
        }
    }

    /**
     * 拼装实时通道地址。
     *
     * @param roomNo 房间号
     * @return 相对地址
     */
    private String wsUrl(String roomNo) {
        String base = wsUrlTemplate == null || wsUrlTemplate.isBlank() ? "/ws/emg/room/" : wsUrlTemplate;
        return base.endsWith("/") ? base + roomNo : base + "/" + roomNo;
    }

    /**
     * 解析成员姓名：目录优先，缺失时用占位名。
     *
     * @param userId   用户 ID
     * @param fallback 登录名，可为空
     * @return 非空姓名
     */
    private String resolveUserName(Long userId, String fallback) {
        EmgMemberInfo info = memberDirectory.lookup(userId);
        if (info != null && info.userName() != null && !info.userName().isBlank()) {
            return info.userName();
        }
        if (fallback != null && !fallback.isBlank()) {
            return fallback;
        }
        return "用户" + userId;
    }

    /**
     * 解析成员部门名。
     *
     * @param userId 用户 ID
     * @return 部门名，可空
     */
    private String resolveDeptName(Long userId) {
        EmgMemberInfo info = memberDirectory.lookup(userId);
        return info == null ? null : info.deptName();
    }

    /**
     * 解析枚举，非法抛 6101。
     *
     * @param type 枚举类型
     * @param raw  原始取值
     * @param <E>  枚举
     * @return 枚举值
     * @throws EmgBizException 非法取值抛 6101
     */
    private <E extends Enum<E>> E parseEnum(Class<E> type, String raw) {
        if (raw == null || raw.isBlank()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "取值不能为空");
        }
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "取值非法：" + raw);
        }
    }

    /**
     * 去空白并转 null。
     *
     * @param value 原值
     * @return 去空白后的值；空串返回 null
     */
    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
