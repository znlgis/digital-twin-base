package com.ruoyi.emg.scheme;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgDataSourceContext;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.collab.EmgRoomSeqService;
import com.ruoyi.emg.domain.dto.EmgSchemeArchiveDto;
import com.ruoyi.emg.domain.dto.EmgSchemeMaterializeDto;
import com.ruoyi.emg.domain.dto.EmgSchemeQueryDto;
import com.ruoyi.emg.domain.dto.EmgSchemeRestoreDto;
import com.ruoyi.emg.domain.dto.EmgSchemeShareDto;
import com.ruoyi.emg.domain.entity.EmgPlotLog;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.entity.EmgScheme;
import com.ruoyi.emg.domain.entity.EmgSchemeShare;
import com.ruoyi.emg.domain.entity.EmgSchemeVersion;
import com.ruoyi.emg.domain.enums.EmgMemberPerm;
import com.ruoyi.emg.domain.enums.EmgSchemeShareTarget;
import com.ruoyi.emg.domain.enums.EmgSchemeStatus;
import com.ruoyi.emg.domain.enums.EmgSnapshotStatus;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgSchemeArchiveVo;
import com.ruoyi.emg.domain.vo.EmgSchemeDeleteVo;
import com.ruoyi.emg.domain.vo.EmgSchemeExportVo;
import com.ruoyi.emg.domain.vo.EmgSchemeMaterializeVo;
import com.ruoyi.emg.domain.vo.EmgSchemePageVo;
import com.ruoyi.emg.domain.vo.EmgSchemePublishVo;
import com.ruoyi.emg.domain.vo.EmgSchemeReplayVo;
import com.ruoyi.emg.domain.vo.EmgSchemeShareResultVo;
import com.ruoyi.emg.domain.vo.EmgSchemeShareVo;
import com.ruoyi.emg.domain.vo.EmgSchemeVersionDetailVo;
import com.ruoyi.emg.domain.vo.EmgSchemeVersionVo;
import com.ruoyi.emg.domain.vo.EmgSchemeVo;
import com.ruoyi.emg.domain.vo.EmgWsEnvelope;
import com.ruoyi.emg.log.EmgEventEnvelopeMapper;
import com.ruoyi.emg.mapper.EmgRoomEventMapper;
import com.ruoyi.emg.mapper.EmgRoomMapper;
import com.ruoyi.emg.mapper.EmgSchemeMapper;
import com.ruoyi.emg.mapper.EmgSchemeShareMapper;
import com.ruoyi.emg.mapper.EmgSchemeVersionMapper;
import com.ruoyi.emg.security.EmgRoomAccessGuard;
import com.ruoyi.emg.service.spi.EmgAuditSpiAdapter;
import com.ruoyi.emg.service.spi.EmgTaskSpiAdapter;
import com.ruoyi.gis.spi.dto.AuditEvent;
import com.ruoyi.gis.spi.dto.TaskSubmitCmd;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 方案服务实现（E701—E712）。
 *
 * <p>依据：详设 §6.8 表 6-14/6-15/6-16、§8.6 表 8-7、业务方案 §5.6 表 5-8/5-9/5-10。</p>
 *
 * <h3>状态机为什么集中在 EmgSchemeStatus</h3>
 * <p>表 5-8 的「允许操作/禁止操作」被发布、共享、删除、归档四个接口共用。
 * 若每个接口各写一遍 {@code if (status == ...)}，「已共享方案被直接删除」这类不可逆错误
 * 迟早会出现一次。这里所有状态判定都走枚举的白名单方法，新增状态只需要改一处。</p>
 *
 * <h3>归档为什么不改房间状态</h3>
 * <p>B0 的 {@code EmgRoomStatus} 预留了 OPEN→ARCHIVED，但 ACB-09 要求「连续三次归档形成
 * 版本 1、2、3」。若第一次归档就把房间置为 ARCHIVED，第二次归档会被
 * {@code EmgRoomAccessGuard#requireWritable} 拒绝（ARCHIVED 不可写），验收项直接不成立。
 * 因此本实现<b>归档不改房间状态</b>，房间的归档态由显式关闭/运维操作进入——
 * 这一点与 B0 包注释里「P4 归档成功后调用 updateStatus」的预期不同，记录为偏差。</p>
 *
 * <h3>版本号为什么取「库内最大值 + 1」而不是 current_version + 1</h3>
 * <p>恢复（E704）也要新版本，而它不经过归档的 current_version 计算路径；
 * 两条路径都改成读 {@code selectMaxVersionNo}，版本号只有一处事实源，
 * 也天然满足「不跳号不复用」（唯一约束 uk_emg_scheme_ver 兜底并发）。</p>
 *
 * <h3>共享为什么写具体版本</h3>
 * <p>表 5-10 关键规则「共享必须指定具体版本，避免共享后归档新版本造成语义歧义」。
 * 入参 versionNo 为空时解析为当前版本号并落 version_id，而不是把共享挂在方案上。</p>
 *
 * <h3>检索为什么强制至少一个条件</h3>
 * <p>详设 §6.8「禁止无条件全表扫描：接口强制要求至少一个条件，或显式声明仅看本人方案」。
 * 两者都没有时返回 <b>6001</b>（参数校验失败或必填缺失）。表 6-14 把 E708 的主要错误码
 * 写成 6103（分页参数非法），但这里缺的是<b>检索条件</b>不是分页参数，
 * 用 6103 会让前端提示「分页参数不正确」，与真实原因不符——记录为该接口的偏差。</p>
 *
 * <h3>物化失败为什么要写状态</h3>
 * <p>见 {@link EmgSchemeMaterializer} 类注释。服务层额外校验「创建人才可物化」，
 * 因为物化会在平台图层目录里创建真实图层，属发布级动作（表 5-10 权限列）。</p>
 *
 * @author 项目实施组
 */
@Service
public class EmgSchemeServiceImpl implements EmgSchemeService {

    private static final Logger log = LoggerFactory.getLogger(EmgSchemeServiceImpl.class);

    /** 分页硬上限（§6.1） */
    private static final int MAX_PAGE_SIZE = 200;

    /** 回放单页上限（详设 §6.9「单次返回不超过 500 条」） */
    private static final int MAX_REPLAY_PAGE_SIZE = 500;

    /** 方案名称长度（详设表 6-15：2 至 120 字） */
    private static final int MIN_SCHEME_NAME = 2;
    private static final int MAX_SCHEME_NAME = 120;

    /** 名称检索最小长度（业务方案 §6.8「限制最小长度 2 字」） */
    private static final int MIN_KEYWORD_LENGTH = 2;

    /** 区划码格式：6 至 12 位数字（GB/T 2260 的省市区县码长度区间） */
    private static final Pattern REGION_CODE_PATTERN = Pattern.compile("^[0-9]{6,12}$");

    /** 方案编号前缀 */
    private static final String SCHEME_NO_PREFIX = "SC";

    /** 默认导出任务类型 */
    private static final String DEFAULT_EXPORT_TASK_TYPE = "EMG_SCHEME_EXPORT";

    private final EmgSchemeMapper schemeMapper;
    private final EmgSchemeVersionMapper versionMapper;
    private final EmgSchemeShareMapper shareMapper;
    private final EmgRoomMapper roomMapper;
    private final EmgRoomEventMapper eventMapper;
    private final EmgRoomLookup roomLookup;
    private final EmgRoomAccessGuard accessGuard;
    private final EmgRoomSeqService seqService;
    private final EmgTaskSpiAdapter taskSpiAdapter;
    private final EmgAuditSpiAdapter auditSpiAdapter;
    private final EmgSchemeSnapshotBuilder snapshotBuilder;
    private final EmgSchemeSnapshotUploader snapshotUploader;
    private final EmgSchemeMaterializer materializer;
    private final ObjectMapper objectMapper;
    private final String exportTaskType;

    /**
     * 构造方案服务。
     *
     * @param schemeMapper     方案 Mapper
     * @param versionMapper    版本 Mapper
     * @param shareMapper      共享 Mapper
     * @param roomMapper       房间 Mapper
     * @param eventMapper      事件 Mapper（回放增量）
     * @param roomLookup       房间读取原语
     * @param accessGuard      准入守卫
     * @param seqService       序号服务（回放上界）
     * @param taskSpiAdapter   SPI-09 异步任务适配器
     * @param auditSpiAdapter  SPI-08 审计适配器
     * @param snapshotBuilder  快照构建器
     * @param snapshotUploader 快照上传器
     * @param materializer     物化器
     * @param objectMapper     JSON 解析器
     * @param exportTaskType   导出任务类型名
     */
    public EmgSchemeServiceImpl(EmgSchemeMapper schemeMapper, EmgSchemeVersionMapper versionMapper,
                                EmgSchemeShareMapper shareMapper, EmgRoomMapper roomMapper,
                                EmgRoomEventMapper eventMapper, EmgRoomLookup roomLookup,
                                EmgRoomAccessGuard accessGuard, EmgRoomSeqService seqService,
                                EmgTaskSpiAdapter taskSpiAdapter, EmgAuditSpiAdapter auditSpiAdapter,
                                EmgSchemeSnapshotBuilder snapshotBuilder,
                                EmgSchemeSnapshotUploader snapshotUploader, EmgSchemeMaterializer materializer,
                                ObjectMapper objectMapper,
                                @Value("${emg.scheme.export-task-type:" + DEFAULT_EXPORT_TASK_TYPE + "}")
                                String exportTaskType) {
        this.schemeMapper = schemeMapper;
        this.versionMapper = versionMapper;
        this.shareMapper = shareMapper;
        this.roomMapper = roomMapper;
        this.eventMapper = eventMapper;
        this.roomLookup = roomLookup;
        this.accessGuard = accessGuard;
        this.seqService = seqService;
        this.taskSpiAdapter = taskSpiAdapter;
        this.auditSpiAdapter = auditSpiAdapter;
        this.snapshotBuilder = snapshotBuilder;
        this.snapshotUploader = snapshotUploader;
        this.materializer = materializer;
        this.objectMapper = objectMapper;
        this.exportTaskType = exportTaskType;
    }

    /**
     * 归档生成版本（E701）。
     *
     * @param dto          入参
     * @param userId       操作人
     * @param deptId       操作人部门
     * @param operatorName 操作人姓名
     * @return 归档结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgSchemeArchiveVo archive(EmgSchemeArchiveDto dto, Long userId, Long deptId, String operatorName) {
        if (dto == null || dto.roomNo() == null || dto.roomNo().isBlank()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "roomNo 不能为空");
        }
        String schemeName = requireSchemeName(dto.schemeName());
        String regionCode = normalizeRegionCode(dto.regionCode());
        EmgRoom room = roomLookup.requireRoom(dto.roomNo());
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireWritable(room, me);
        // 表 5-10：归档为方案要求「房间成员且为 EDIT 或房主」
        accessGuard.requireOwnerOrPerm(room, me, userId, EmgMemberPerm.EDIT);
        String eventType = dto.eventType() == null || dto.eventType().isBlank()
                ? room.getEventType() : dto.eventType().trim();
        if (eventType == null || eventType.isBlank()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "事件类型不能为空");
        }
        boolean createNew = Boolean.TRUE.equals(dto.createNew());
        EmgScheme scheme = createNew ? null
                : EmgDataSourceContext.runOnSlave(
                        () -> schemeMapper.selectByRoomAndName(room.getRoomId(), schemeName, userId));
        if (scheme != null) {
            EmgSchemeStatus status = requireStatus(scheme);
            if (!status.canArchive()) {
                throw new EmgBizException(EmgErrorCode.SCHEME_STATE_ILLEGAL,
                        "方案处于 " + status + " 状态，不允许归档新版本");
            }
        }
        String schemeNo = scheme == null ? nextSchemeNo(eventType) : scheme.getSchemeNo();
        int versionNo = scheme == null ? 1
                : EmgDataSourceContext.runOnSlave(() -> versionMapper.selectMaxVersionNo(scheme.getSchemeId())) + 1;
        EmgSchemeSnapshotBuilder.Snapshot snapshot = snapshotBuilder.build(room, schemeNo, schemeName,
                eventType, regionCode, versionNo, userId, deptId, accessGuard.isOwner(room, userId));
        Long schemeId;
        if (scheme == null) {
            EmgScheme created = new EmgScheme();
            created.setSchemeNo(schemeNo);
            created.setSchemeName(schemeName);
            created.setEventType(eventType);
            created.setEventRef(blankToNull(dto.eventRef()));
            created.setRegionCode(regionCode);
            created.setDescription(blankToNull(dto.description()));
            created.setRoomId(room.getRoomId());
            created.setStatus(EmgSchemeStatus.DRAFT.name());
            created.setCurrentVersion(versionNo);
            created.setCreatedBy(userId);
            created.setDeleted(Boolean.FALSE);
            EmgDataSourceContext.runOnSlave(() -> schemeMapper.insert(created));
            schemeId = created.getSchemeId();
        } else {
            schemeId = scheme.getSchemeId();
            EmgScheme update = new EmgScheme();
            update.setSchemeId(schemeId);
            update.setCurrentVersion(versionNo);
            if (dto.regionCode() != null) {
                update.setRegionCode(regionCode);
            }
            if (dto.eventRef() != null) {
                update.setEventRef(blankToNull(dto.eventRef()));
            }
            if (dto.description() != null) {
                update.setDescription(blankToNull(dto.description()));
            }
            EmgDataSourceContext.runOnSlave(() -> schemeMapper.updateSelective(update));
        }
        EmgSchemeVersion version = new EmgSchemeVersion();
        version.setSchemeId(schemeId);
        version.setVersionNo(versionNo);
        version.setSnapshotSize((long) snapshot.size());
        version.setChecksum(snapshot.checksum());
        version.setSnapshotData(snapshot.json());
        version.setSnapshotSeq(snapshot.seq());
        version.setPlotCount(snapshot.plotCount());
        version.setActionCount(snapshot.actionCount());
        version.setChangeNote(blankToNull(dto.changeNote()));
        version.setCreatedBy(userId);
        version.setIsPublished(Boolean.FALSE);
        version.setSnapshotStatus(EmgSnapshotStatus.PENDING.name());
        EmgDataSourceContext.runOnSlave(() -> versionMapper.insert(version));
        // 异步上传快照文件：事务提交后执行（见 EmgSchemeSnapshotUploader 类注释）
        snapshotUploader.submitAfterCommit(
                EmgSchemeSnapshotBuilder.objectName(schemeNo, versionNo, snapshot.checksum()),
                snapshot.json(), version.getVersionId());
        audit(userId, "ARCHIVE", schemeId, "归档版本 " + versionNo + "，图形 " + snapshot.plotCount()
                + " 个，操作人 " + operatorName);
        log.info("方案已归档：schemeId={}, schemeNo={}, versionNo={}, plots={}, actions={}", schemeId,
                schemeNo, versionNo, snapshot.plotCount(), snapshot.actionCount());
        return new EmgSchemeArchiveVo(schemeId, schemeNo, versionNo, snapshot.plotCount(),
                snapshot.actionCount(), EmgSnapshotStatus.PENDING.name());
    }

    /**
     * 版本列表（E702）。
     *
     * @param schemeId 方案 ID
     * @param userId   查看者
     * @param deptId   查看者部门
     * @return 版本列表
     */
    @Override
    public List<EmgSchemeVersionVo> versions(Long schemeId, Long userId, Long deptId) {
        requireReadable(schemeId, userId, deptId);
        List<EmgSchemeVersion> rows = EmgDataSourceContext.runOnSlave(
                () -> versionMapper.selectListByScheme(schemeId));
        List<EmgSchemeVersionVo> vos = new ArrayList<>(rows.size());
        for (EmgSchemeVersion row : rows) {
            vos.add(new EmgSchemeVersionVo(row.getVersionId(), row.getVersionNo(), row.getPlotCount(),
                    row.getActionCount(), row.getChangeNote(), row.getCreatedBy(), row.getCreateTime(),
                    row.getIsPublished(), row.getSnapshotStatus()));
        }
        return List.copyOf(vos);
    }

    /**
     * 版本详情（E703）。
     *
     * @param schemeId  方案 ID
     * @param versionNo 版本号
     * @param userId    查看者
     * @param deptId    查看者部门
     * @return 版本详情
     */
    @Override
    public EmgSchemeVersionDetailVo versionDetail(Long schemeId, Integer versionNo, Long userId, Long deptId) {
        requireReadable(schemeId, userId, deptId);
        EmgSchemeVersion version = requireVersion(schemeId, versionNo);
        return toVersionDetail(version);
    }

    /**
     * 恢复为新版本（E704）。
     *
     * @param schemeId     方案 ID
     * @param versionNo    源版本号
     * @param dto          入参
     * @param userId       操作人
     * @param operatorName 操作人姓名
     * @return 新版本信息
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgSchemeArchiveVo restore(Long schemeId, Integer versionNo, EmgSchemeRestoreDto dto, Long userId,
                                      String operatorName) {
        EmgScheme scheme = requireReadable(schemeId, userId, null);
        requireCreator(scheme, userId);
        EmgSchemeStatus status = requireStatus(scheme);
        if (!status.canRestore()) {
            throw new EmgBizException(EmgErrorCode.SCHEME_STATE_ILLEGAL,
                    "方案处于 " + status + " 状态，不允许恢复为新版本");
        }
        EmgSchemeVersion source = requireVersion(schemeId, versionNo);
        if (source.getSnapshotData() == null || source.getSnapshotData().isBlank()) {
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "源版本快照缺失，无法恢复");
        }
        int newVersionNo = EmgDataSourceContext.runOnSlave(
                () -> versionMapper.selectMaxVersionNo(schemeId)) + 1;
        String note = dto == null || dto.changeNote() == null || dto.changeNote().isBlank()
                ? "恢复自版本 " + versionNo : dto.changeNote().trim();
        EmgSchemeVersion restored = new EmgSchemeVersion();
        restored.setSchemeId(schemeId);
        restored.setVersionNo(newVersionNo);
        restored.setSnapshotSize(source.getSnapshotSize());
        restored.setChecksum(source.getChecksum());
        restored.setSnapshotData(source.getSnapshotData());
        restored.setSnapshotSeq(source.getSnapshotSeq());
        restored.setPlotCount(source.getPlotCount());
        restored.setActionCount(source.getActionCount());
        restored.setChangeNote(note);
        restored.setCreatedBy(userId);
        restored.setIsPublished(Boolean.FALSE);
        restored.setSnapshotStatus(source.getSnapshotStatus());
        EmgDataSourceContext.runOnSlave(() -> versionMapper.insert(restored));
        EmgScheme update = new EmgScheme();
        update.setSchemeId(schemeId);
        update.setCurrentVersion(newVersionNo);
        // 业务方案表 5-8：ARCHIVED「恢复后回到草稿」；其余状态恢复后同样回到草稿，
        // 因为恢复产生的是一份未发布的新内容，直接沿用「已发布」会让它未经确认就对外可见。
        update.setStatus(EmgSchemeStatus.DRAFT.name());
        EmgDataSourceContext.runOnSlave(() -> schemeMapper.updateSelective(update));
        if (EmgSnapshotStatus.READY.name().equals(source.getSnapshotStatus())) {
            snapshotUploader.submitAfterCommit(
                    EmgSchemeSnapshotBuilder.objectName(scheme.getSchemeNo(), newVersionNo, source.getChecksum()),
                    source.getSnapshotData(), restored.getVersionId());
        }
        audit(userId, "RESTORE", schemeId, "从版本 " + versionNo + " 恢复为新版本 " + newVersionNo
                + "，操作人 " + operatorName);
        log.info("方案版本已恢复为新版本：schemeId={}, from={}, new={}", schemeId, versionNo, newVersionNo);
        return new EmgSchemeArchiveVo(schemeId, scheme.getSchemeNo(), newVersionNo,
                source.getPlotCount() == null ? 0 : source.getPlotCount(),
                source.getActionCount() == null ? 0 : source.getActionCount(),
                source.getSnapshotStatus());
    }

    /**
     * 发布方案（E705）。
     *
     * @param schemeId 方案 ID
     * @param userId   操作人
     * @return 发布结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgSchemePublishVo publish(Long schemeId, Long userId) {
        EmgScheme scheme = requireReadable(schemeId, userId, null);
        requireCreator(scheme, userId);
        EmgSchemeStatus status = requireStatus(scheme);
        if (!status.canPublish()) {
            throw new EmgBizException(EmgErrorCode.SCHEME_STATE_ILLEGAL,
                    "方案处于 " + status + " 状态，不允许发布");
        }
        long versionCount = EmgDataSourceContext.runOnSlave(() -> versionMapper.countByScheme(schemeId));
        if (versionCount <= 0) {
            // 「无版本时返回 6114」（表 8-7 第 8 步）
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "方案尚无版本，不能发布");
        }
        boolean alreadyPublished = EmgSchemeStatus.PUBLISHED.name().equals(scheme.getStatus())
                || EmgSchemeStatus.SHARED.name().equals(scheme.getStatus());
        OffsetDateTime publishTime = alreadyPublished && scheme.getPublishTime() != null
                ? scheme.getPublishTime() : OffsetDateTime.now();
        Long publisherId = alreadyPublished && scheme.getPublisherId() != null
                ? scheme.getPublisherId() : userId;
        String targetStatus = EmgSchemeStatus.SHARED.name().equals(scheme.getStatus())
                ? EmgSchemeStatus.SHARED.name() : EmgSchemeStatus.PUBLISHED.name();
        EmgDataSourceContext.runOnSlave(() -> schemeMapper.updatePublish(schemeId, publisherId,
                publishTime, targetStatus));
        EmgDataSourceContext.runOnSlave(() -> versionMapper.markPublished(schemeId, scheme.getCurrentVersion()));
        audit(userId, "PUBLISH", schemeId, "发布版本 " + scheme.getCurrentVersion());
        log.info("方案已发布：schemeId={}, versionNo={}, idempotent={}",
                schemeId, scheme.getCurrentVersion(), alreadyPublished);
        return new EmgSchemePublishVo(schemeId, targetStatus, publisherId, publishTime,
                scheme.getCurrentVersion(), alreadyPublished);
    }

    /**
     * 共享方案（E706）。
     *
     * @param schemeId 方案 ID
     * @param dto      入参
     * @param userId   操作人
     * @return 共享结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgSchemeShareResultVo share(Long schemeId, EmgSchemeShareDto dto, Long userId) {
        EmgScheme scheme = requireReadable(schemeId, userId, null);
        requireCreator(scheme, userId);
        EmgSchemeStatus status = requireStatus(scheme);
        if (!status.canShare()) {
            throw new EmgBizException(EmgErrorCode.SCHEME_STATE_ILLEGAL,
                    "方案处于 " + status + " 状态，需先发布才能共享");
        }
        if (dto == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "共享入参不能为空");
        }
        EmgSchemeShareTarget target = EmgSchemeShareTarget.fromCode(dto.targetType())
                .orElseThrow(() -> new EmgBizException(EmgErrorCode.SHARE_TARGET_INVALID,
                        "共享目标类型必须是 DEPT/ROLE/USER"));
        if (dto.targetId() == null || dto.targetId() <= 0) {
            throw new EmgBizException(EmgErrorCode.SHARE_TARGET_INVALID, "共享目标 ID 无效");
        }
        int versionNo = dto.versionNo() == null ? scheme.getCurrentVersion() : dto.versionNo();
        EmgSchemeVersion version = requireVersion(schemeId, versionNo);
        EmgSchemeShare existing = EmgDataSourceContext.runOnSlave(() -> shareMapper.selectActive(schemeId,
                version.getVersionId(), target.name(), dto.targetId()));
        Long shareId;
        if (existing != null) {
            // 业务方案 §5.6 异常处理：重复共享同一目标时更新原记录而非新增
            EmgDataSourceContext.runOnSlave(() -> shareMapper.refresh(existing.getShareId(),
                    OffsetDateTime.now(), dto.expireAt(), userId));
            shareId = existing.getShareId();
        } else {
            EmgSchemeShare share = new EmgSchemeShare();
            share.setSchemeId(schemeId);
            share.setVersionId(version.getVersionId());
            share.setTargetType(target.name());
            share.setTargetId(dto.targetId());
            share.setPerm("READ");
            share.setSharedBy(userId);
            share.setExpireAt(dto.expireAt());
            share.setRevoked(Boolean.FALSE);
            EmgDataSourceContext.runOnSlave(() -> shareMapper.insert(share));
            shareId = share.getShareId();
        }
        if (!EmgSchemeStatus.SHARED.name().equals(scheme.getStatus())) {
            EmgDataSourceContext.runOnSlave(() -> schemeMapper.updateStatus(schemeId,
                    EmgSchemeStatus.SHARED.name(), OffsetDateTime.now()));
        }
        EmgSchemeShare saved = EmgDataSourceContext.runOnSlave(() -> shareMapper.selectById(shareId));
        List<EmgSchemeShareVo> shares = listShares(schemeId);
        audit(userId, "SHARE", schemeId, "共享给 " + target + ":" + dto.targetId()
                + " 版本 " + versionNo);
        log.info("方案已共享：schemeId={}, target={}:{}, versionNo={}", schemeId, target, dto.targetId(), versionNo);
        return new EmgSchemeShareResultVo(toShareVo(saved, versionNo), shares,
                EmgSchemeStatus.SHARED.name());
    }

    /**
     * 撤销共享（E707）。
     *
     * @param shareId 共享 ID
     * @param userId  操作人
     * @return 撤销后的共享记录
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgSchemeShareVo revoke(Long shareId, Long userId) {
        if (shareId == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "shareId 不能为空");
        }
        EmgSchemeShare share = EmgDataSourceContext.runOnSlave(() -> shareMapper.selectById(shareId));
        if (share == null) {
            throw new EmgBizException(EmgErrorCode.GRANT_NOT_FOUND, "共享记录不存在");
        }
        if (Boolean.TRUE.equals(share.getRevoked())) {
            throw new EmgBizException(EmgErrorCode.GRANT_NOT_FOUND, "共享记录已撤销");
        }
        EmgScheme scheme = requireReadable(share.getSchemeId(), userId, null);
        requireCreator(scheme, userId);
        EmgDataSourceContext.runOnSlave(() -> shareMapper.revoke(shareId, OffsetDateTime.now()));
        long active = EmgDataSourceContext.runOnSlave(() -> shareMapper.countActiveByScheme(share.getSchemeId()));
        if (active == 0 && EmgSchemeStatus.SHARED.name().equals(scheme.getStatus())) {
            // 表 5-8：SHARED「全部共享撤销后回到已发布」
            EmgDataSourceContext.runOnSlave(() -> schemeMapper.updateStatus(scheme.getSchemeId(),
                    EmgSchemeStatus.PUBLISHED.name(), OffsetDateTime.now()));
        }
        EmgSchemeShare revoked = EmgDataSourceContext.runOnSlave(() -> shareMapper.selectById(shareId));
        Integer versionNo = versionNoOf(revoked.getSchemeId(), revoked.getVersionId());
        audit(userId, "REVOKE_SHARE", share.getSchemeId(), "撤销共享 " + shareId);
        log.info("方案共享已撤销：shareId={}, schemeId={}", shareId, share.getSchemeId());
        return toShareVo(revoked, versionNo);
    }

    /**
     * 方案检索（E708）。
     *
     * @param query  检索条件
     * @param userId 查看者
     * @param deptId 查看者部门
     * @return 分页结果
     */
    @Override
    public EmgSchemePageVo page(EmgSchemeQueryDto query, Long userId, Long deptId) {
        if (query == null || !query.hasAnyCondition()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID,
                    "至少需要一个检索条件，或显式声明仅看本人方案（mine=true）");
        }
        String schemeName = blankToNull(query.schemeName());
        if (schemeName != null && schemeName.length() < MIN_KEYWORD_LENGTH) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID,
                    "方案名称检索至少 " + MIN_KEYWORD_LENGTH + " 个字");
        }
        String regionCode = blankToNull(query.regionCode());
        if (regionCode != null && !REGION_CODE_PATTERN.matcher(regionCode).matches()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "行政区划码格式不正确");
        }
        if (query.beginTime() != null && query.endTime() != null
                && query.beginTime().isAfter(query.endTime())) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_TIME_RANGE_INVALID, "起始时间不得晚于结束时间");
        }
        List<String> statuses = normalizeStatuses(query.statuses());
        int size = normalizePageSize(query.pageSize());
        int num = normalizePageNum(query.pageNum());
        boolean mineOnly = Boolean.TRUE.equals(query.mine());
        String eventType = blankToNull(query.eventType());
        long total = EmgDataSourceContext.runOnSlave(() -> schemeMapper.countPage(schemeName, eventType,
                regionCode, statuses, query.beginTime(), query.endTime(), query.createdBy(), userId,
                deptId, mineOnly));
        List<EmgScheme> rows = EmgDataSourceContext.runOnSlave(() -> schemeMapper.selectPage(schemeName,
                eventType, regionCode, statuses, query.beginTime(), query.endTime(), query.createdBy(),
                userId, deptId, mineOnly, (num - 1) * size, size));
        List<EmgSchemeVo> vos = new ArrayList<>(rows.size());
        for (EmgScheme row : rows) {
            vos.add(toSchemeVo(row, findRoomNo(row.getRoomId())));
        }
        return new EmgSchemePageVo(List.copyOf(vos), total, num, size);
    }

    /**
     * 删除方案（E709）。
     *
     * @param schemeId 方案 ID
     * @param userId   操作人
     * @return 删除结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgSchemeDeleteVo delete(Long schemeId, Long userId) {
        EmgScheme scheme = requireReadable(schemeId, userId, null);
        requireCreator(scheme, userId);
        long active = EmgDataSourceContext.runOnSlave(() -> shareMapper.countActiveByScheme(schemeId));
        if (active > 0 || EmgSchemeStatus.SHARED.name().equals(scheme.getStatus())) {
            // 表 5-8：已共享方案禁止直接删除，须先撤销全部共享（6026）
            throw new EmgBizException(EmgErrorCode.SCHEME_STATE_ILLEGAL,
                    "方案仍有 " + active + " 条有效共享，请先撤销全部共享再删除");
        }
        EmgDataSourceContext.runOnSlave(() -> schemeMapper.markDeleted(schemeId, OffsetDateTime.now()));
        audit(userId, "DELETE", schemeId, "删除方案 " + scheme.getSchemeNo());
        log.info("方案已删除：schemeId={}, userId={}", schemeId, userId);
        return new EmgSchemeDeleteVo(schemeId, true);
    }

    /**
     * 导出方案包（E710）。
     *
     * @param schemeId 方案 ID
     * @param userId   操作人
     * @return 异步任务号
     */
    @Override
    public EmgSchemeExportVo export(Long schemeId, Long userId) {
        EmgScheme scheme = requireReadable(schemeId, userId, null);
        EmgSchemeVersion version = requireVersion(schemeId, scheme.getCurrentVersion());
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("schemeId", schemeId);
        params.put("schemeNo", scheme.getSchemeNo());
        params.put("versionNo", version.getVersionNo());
        params.put("snapshotPath", version.getSnapshotPath());
        params.put("checksum", version.getChecksum());
        params.put("format", "ZIP");
        Long taskId = taskSpiAdapter.submit(new TaskSubmitCmd(exportTaskType,
                scheme.getSchemeNo() + ":" + version.getVersionNo() + ":" + userId, params));
        audit(userId, "EXPORT", schemeId, "导出方案包 版本 " + version.getVersionNo());
        log.info("方案导出任务已提交：schemeId={}, taskId={}", schemeId, taskId);
        return new EmgSchemeExportVo(String.valueOf(taskId));
    }

    /**
     * 物化为平台图层（E711）。
     *
     * @param schemeId 方案 ID
     * @param dto      入参
     * @param userId   操作人
     * @return 物化结果
     */
    @Override
    public EmgSchemeMaterializeVo materialize(Long schemeId, EmgSchemeMaterializeDto dto, Long userId) {
        EmgScheme scheme = requireReadable(schemeId, userId, null);
        requireCreator(scheme, userId);
        EmgSchemeVersion version = requireVersion(schemeId, scheme.getCurrentVersion());
        EmgSchemeMaterializer.Result result = materializer.materialize(scheme, version,
                dto == null ? null : dto.layerName(), dto == null ? null : dto.layerId());
        audit(userId, "MATERIALIZE", schemeId, "物化到图层 " + result.layerId()
                + "，要素 " + result.featureCount() + " 条");
        log.info("方案已物化：schemeId={}, layerId={}, features={}", schemeId, result.layerId(),
                result.featureCount());
        return new EmgSchemeMaterializeVo(schemeId, result.layerId(), result.featureCount(),
                com.ruoyi.emg.domain.enums.EmgMaterializeStatus.SUCCESS.name());
    }

    /**
     * 方案重放数据（E712）。
     *
     * @param schemeId 方案 ID
     * @param afterSeq 起始序号
     * @param pageSize 单页条数
     * @param userId   查看者
     * @param deptId   查看者部门
     * @return 重放数据
     */
    @Override
    public EmgSchemeReplayVo replay(Long schemeId, Long afterSeq, Integer pageSize, Long userId, Long deptId) {
        EmgScheme scheme = requireReadable(schemeId, userId, deptId);
        int size = pageSize == null ? MAX_REPLAY_PAGE_SIZE : pageSize;
        if (size < 1 || size > MAX_REPLAY_PAGE_SIZE) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID,
                    "pageSize 必须在 1—" + MAX_REPLAY_PAGE_SIZE + " 之间");
        }
        long from = afterSeq == null ? 0L : afterSeq;
        if (from < 0) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID, "afterSeq 不得为负数");
        }
        int versionNo = scheme.getCurrentVersion();
        EmgSchemeVersion version = versionNo >= 1 ? requireVersion(schemeId, versionNo) : null;
        JsonNode plots = objectMapper.createArrayNode();
        long snapshotSeq = 0L;
        String baseMode = "EMPTY";
        if (version != null && version.getSnapshotData() != null && !version.getSnapshotData().isBlank()) {
            try {
                JsonNode snapshot = objectMapper.readTree(version.getSnapshotData());
                JsonNode snapshotPlots = snapshot.get("plots");
                if (snapshotPlots != null) {
                    plots = snapshotPlots;
                }
                snapshotSeq = version.getSnapshotSeq() == null ? 0L : version.getSnapshotSeq();
                baseMode = "SNAPSHOT";
            } catch (Exception e) {
                log.warn("方案快照解析失败，重放首帧降级为空图：schemeId={}, cause={}", schemeId, e.getMessage());
            }
        }
        List<EmgWsEnvelope> events = new ArrayList<>();
        long nextAfterSeq = from;
        long maxSeq = 0L;
        boolean hasMore = false;
        if (scheme.getRoomId() != null) {
            maxSeq = EmgDataSourceContext.runOnSlave(() -> seqService.currentMaxSeq(scheme.getRoomId()));
            if (from > maxSeq) {
                throw new EmgBizException(EmgErrorCode.REPLAY_SEQ_OUT_OF_RANGE,
                        "回放序号超出范围：afterSeq=" + from + ", currentMax=" + maxSeq);
            }
            Long roomId = scheme.getRoomId();
            // 捕获到 final 局部变量：maxSeq 在分支内赋值，直接进 lambda 不是 effectively final
            long seqFrom = from;
            long seqUpper = maxSeq;
            int limit = size + 1;
            List<EmgPlotLog> rows = EmgDataSourceContext.runOnSlave(
                    () -> eventMapper.selectSeqRange(roomId, seqFrom, seqUpper, limit));
            hasMore = rows.size() > size;
            if (hasMore) {
                rows = new ArrayList<>(rows.subList(0, size));
            }
            String roomNo = findRoomNo(roomId);
            for (EmgPlotLog row : rows) {
                events.add(EmgEventEnvelopeMapper.toEnvelope(roomNo, row));
                nextAfterSeq = Math.max(nextAfterSeq, row.getSeqNo());
            }
        }
        return new EmgSchemeReplayVo(schemeId, versionNo, snapshotSeq, baseMode, plots, List.copyOf(events),
                nextAfterSeq, maxSeq, hasMore);
    }

    /**
     * 要求方案可读并返回方案。
     *
     * <p>可见性口径：创建人本人、被共享给本人/本部门（未撤销且未到期）、
     * 以及来源房间的成员（房间成员天然可看）。三者都不满足时统一返回 6114，
     * 不区分「不存在」与「不可见」——避免通过错误码差异探测方案是否存在。</p>
     *
     * @param schemeId 方案 ID
     * @param userId   查看者
     * @param deptId   查看者部门，可空
     * @return 方案
     */
    private EmgScheme requireReadable(Long schemeId, Long userId, Long deptId) {
        if (schemeId == null) {
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "方案不存在或不可见");
        }
        EmgScheme scheme = EmgDataSourceContext.runOnSlave(() -> schemeMapper.selectById(schemeId));
        if (scheme == null) {
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "方案不存在或不可见");
        }
        if (Objects.equals(scheme.getCreatedBy(), userId)) {
            return scheme;
        }
        boolean shared = false;
        List<EmgSchemeShare> shares = EmgDataSourceContext.runOnSlave(() -> shareMapper.selectByScheme(schemeId));
        OffsetDateTime now = OffsetDateTime.now();
        for (EmgSchemeShare share : shares) {
            if (Boolean.TRUE.equals(share.getRevoked())) {
                continue;
            }
            if (share.getExpireAt() != null && share.getExpireAt().isBefore(now)) {
                continue;
            }
            boolean hitUser = "USER".equals(share.getTargetType()) && Objects.equals(share.getTargetId(), userId);
            boolean hitDept = deptId != null && "DEPT".equals(share.getTargetType())
                    && Objects.equals(share.getTargetId(), deptId);
            if (hitUser || hitDept) {
                shared = true;
                break;
            }
        }
        if (shared) {
            return scheme;
        }
        if (scheme.getRoomId() != null) {
            EmgRoom room = EmgDataSourceContext.runOnSlave(() -> roomMapper.selectByRoomId(scheme.getRoomId()));
            if (room != null) {
                EmgRoomMember member = roomLookup.findMember(room.getRoomId(), userId);
                if (member != null && "ACTIVE".equals(member.getStatus())) {
                    return scheme;
                }
            }
        }
        throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "方案不存在或不可见");
    }

    /**
     * 要求当前用户是方案创建人（发布、共享、删除、物化的附加条件）。
     *
     * @param scheme 方案
     * @param userId 操作人
     */
    private void requireCreator(EmgScheme scheme, Long userId) {
        if (!Objects.equals(scheme.getCreatedBy(), userId)) {
            throw new EmgBizException(EmgErrorCode.PERMISSION_DENIED, "仅方案创建人可执行该操作");
        }
    }

    /**
     * 读取状态并校验可识别。
     *
     * @param scheme 方案
     * @return 状态
     */
    private EmgSchemeStatus requireStatus(EmgScheme scheme) {
        return EmgSchemeStatus.fromCode(scheme.getStatus())
                .orElseThrow(() -> new EmgBizException(EmgErrorCode.SCHEME_STATE_ILLEGAL,
                        "方案状态异常：" + scheme.getStatus()));
    }

    /**
     * 读取必需版本。
     *
     * @param schemeId  方案 ID
     * @param versionNo 版本号
     * @return 版本
     */
    private EmgSchemeVersion requireVersion(Long schemeId, Integer versionNo) {
        if (versionNo == null || versionNo < 1) {
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "方案尚无版本");
        }
        EmgSchemeVersion version = EmgDataSourceContext.runOnSlave(
                () -> versionMapper.selectBySchemeAndNo(schemeId, versionNo));
        if (version == null) {
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "版本不存在：" + versionNo);
        }
        return version;
    }

    /**
     * 版本实体转详情（解析快照正文）。
     *
     * @param version 版本
     * @return 详情
     */
    private EmgSchemeVersionDetailVo toVersionDetail(EmgSchemeVersion version) {
        JsonNode snapshot = null;
        if (version.getSnapshotData() != null && !version.getSnapshotData().isBlank()) {
            try {
                snapshot = objectMapper.readTree(version.getSnapshotData());
            } catch (Exception e) {
                // 快照损坏：详情仍返回统计字段，snapshot 置空并告警；
                // 让调用方看到「版本存在但快照损坏」比整个详情 500 更可诊断（表 5-9 异常处理）
                log.warn("版本快照解析失败：versionId={}, cause={}", version.getVersionId(), e.getMessage());
            }
        }
        return new EmgSchemeVersionDetailVo(version.getVersionNo(), version.getPlotCount(),
                version.getActionCount(), version.getChecksum(), version.getSnapshotSeq(),
                version.getChangeNote(), version.getCreatedBy(), version.getCreateTime(),
                version.getIsPublished(), version.getSnapshotStatus(), snapshot);
    }

    /**
     * 列出方案共享记录。
     *
     * @param schemeId 方案 ID
     * @return 共享视图列表
     */
    private List<EmgSchemeShareVo> listShares(Long schemeId) {
        List<EmgSchemeShare> shares = EmgDataSourceContext.runOnSlave(() -> shareMapper.selectByScheme(schemeId));
        List<EmgSchemeShareVo> vos = new ArrayList<>(shares.size());
        for (EmgSchemeShare share : shares) {
            vos.add(toShareVo(share, versionNoOf(share.getSchemeId(), share.getVersionId())));
        }
        return List.copyOf(vos);
    }

    /**
     * 共享实体转视图。
     *
     * @param share     共享
     * @param versionNo 版本号，可空
     * @return 视图
     */
    private EmgSchemeShareVo toShareVo(EmgSchemeShare share, Integer versionNo) {
        if (share == null) {
            throw new EmgBizException(EmgErrorCode.GRANT_NOT_FOUND, "共享记录不存在");
        }
        return new EmgSchemeShareVo(share.getShareId(), share.getSchemeId(), share.getVersionId(),
                versionNo, share.getTargetType(), share.getTargetId(), share.getPerm(), share.getSharedBy(),
                share.getShareTime(), share.getExpireAt(), share.getRevoked(), share.getRevokeTime());
    }

    /**
     * 按版本 ID 反查版本号。
     *
     * @param schemeId  方案 ID
     * @param versionId 版本 ID，可空
     * @return 版本号；查不到返回 null
     */
    private Integer versionNoOf(Long schemeId, Long versionId) {
        if (versionId == null) {
            return null;
        }
        EmgSchemeVersion version = EmgDataSourceContext.runOnSlave(() -> versionMapper.selectById(versionId));
        return version == null ? null : version.getVersionNo();
    }

    /**
     * 方案实体转视图。
     *
     * @param scheme 方案
     * @param roomNo 房间号，可空
     * @return 视图
     */
    private EmgSchemeVo toSchemeVo(EmgScheme scheme, String roomNo) {
        return new EmgSchemeVo(scheme.getSchemeId(), scheme.getSchemeNo(), scheme.getSchemeName(),
                scheme.getEventType(), scheme.getEventRef(), scheme.getRegionCode(), scheme.getDescription(),
                scheme.getRoomId(), roomNo, scheme.getStatus(), scheme.getCurrentVersion(),
                scheme.getPublisherId(), scheme.getPublishTime(), scheme.getCreatedBy(),
                scheme.getCreateTime(), scheme.getMaterializeStatus());
    }

    /**
     * 查房间号。
     *
     * @param roomId 房间 ID，可空
     * @return 房间号；查不到返回 null
     */
    private String findRoomNo(Long roomId) {
        if (roomId == null) {
            return null;
        }
        EmgRoom room = EmgDataSourceContext.runOnSlave(() -> roomMapper.selectByRoomId(roomId));
        return room == null ? null : room.getRoomNo();
    }

    /**
     * 生成方案编号：SC + 事件类型 + 日期 + 4 位序列。
     *
     * <p>与房间号（EmgRoomNoGenerator）同一思路：前缀 + 当日最大序列 + 1。
     * 用库内最大值而不是 Redis 计数，是因为方案归档频率低（每天几十次），
     * 一次 max 查询的成本可以忽略，却省掉了一个跨实例一致性风险。</p>
     *
     * @param eventType 事件类型
     * @return 方案编号
     */
    private String nextSchemeNo(String eventType) {
        String prefix = SCHEME_NO_PREFIX + eventType + OffsetDateTime.now()
                .format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String max = EmgDataSourceContext.runOnSlave(() -> schemeMapper.selectMaxSchemeNoByPrefix(prefix));
        int next = 1;
        if (max != null && max.length() > prefix.length()) {
            try {
                next = Integer.parseInt(max.substring(prefix.length())) + 1;
            } catch (NumberFormatException e) {
                next = 1;
            }
        }
        return prefix + String.format("%04d", next);
    }

    /**
     * 校验方案名称。
     *
     * @param name 名称
     * @return 去空白后的名称
     */
    private String requireSchemeName(String name) {
        if (name == null || name.isBlank()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "方案名称不能为空");
        }
        String trimmed = name.trim();
        if (trimmed.length() < MIN_SCHEME_NAME || trimmed.length() > MAX_SCHEME_NAME) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID,
                    "方案名称应为 " + MIN_SCHEME_NAME + "—" + MAX_SCHEME_NAME + " 字");
        }
        return trimmed;
    }

    /**
     * 校验区划码。
     *
     * @param regionCode 区划码
     * @return 归一后的区划码，可空
     */
    private String normalizeRegionCode(String regionCode) {
        String trimmed = blankToNull(regionCode);
        if (trimmed == null) {
            return null;
        }
        if (!REGION_CODE_PATTERN.matcher(trimmed).matches()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "行政区划码应为 6—12 位数字");
        }
        return trimmed;
    }

    /**
     * 归一并校验状态列表。
     *
     * @param statuses 入参
     * @return 状态名列表
     */
    private List<String> normalizeStatuses(List<String> statuses) {
        if (statuses == null || statuses.isEmpty()) {
            return List.of();
        }
        List<String> normalized = new ArrayList<>(statuses.size());
        for (String status : statuses) {
            if (status == null || status.isBlank()) {
                continue;
            }
            normalized.add(EmgSchemeStatus.fromCode(status)
                    .orElseThrow(() -> new EmgBizException(EmgErrorCode.PARAM_INVALID,
                            "方案状态非法：" + status))
                    .name());
        }
        return List.copyOf(normalized);
    }

    /**
     * 写审计（SPI-08，失败不影响业务）。
     *
     * @param userId   操作人
     * @param action   动作
     * @param schemeId 方案 ID
     * @param detail   详情
     */
    private void audit(Long userId, String action, Long schemeId, String detail) {
        try {
            auditSpiAdapter.record(new AuditEvent(userId, "emg-scheme", action, "SCHEME",
                    String.valueOf(schemeId), detail, null, null));
        } catch (RuntimeException e) {
            // 审计是旁路能力：适配器本身不抛，这里再兜一层避免审计实现变更把业务带崩（表 8-8）
            log.warn("方案审计写入失败：action={}, schemeId={}, cause={}", action, schemeId, e.getMessage());
        }
    }

    /**
     * 归一页码。
     *
     * @param pageNum 入参
     * @return 页码
     */
    private int normalizePageNum(Integer pageNum) {
        if (pageNum == null) {
            return 1;
        }
        if (pageNum < 1) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID, "页码必须从 1 起");
        }
        return pageNum;
    }

    /**
     * 归一每页条数。
     *
     * @param pageSize 入参
     * @return 条数
     */
    private int normalizePageSize(Integer pageSize) {
        if (pageSize == null) {
            return 20;
        }
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID,
                    "pageSize 必须在 1—" + MAX_PAGE_SIZE + " 之间");
        }
        return pageSize;
    }

    /**
     * 空串转 null。
     *
     * @param value 入参
     * @return null 或去空白值
     */
    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

}
