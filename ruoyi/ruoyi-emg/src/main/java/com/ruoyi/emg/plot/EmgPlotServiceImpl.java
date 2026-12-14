package com.ruoyi.emg.plot;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.ruoyi.emg.collab.EmgDataSourceContext;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.domain.dto.EmgEventAppendCmd;
import com.ruoyi.emg.domain.dto.EmgPlotBatchPermDto;
import com.ruoyi.emg.domain.dto.EmgPlotCreateDto;
import com.ruoyi.emg.domain.dto.EmgPlotLockDto;
import com.ruoyi.emg.domain.dto.EmgPlotPermDto;
import com.ruoyi.emg.domain.dto.EmgPlotUpdateDto;
import com.ruoyi.emg.domain.dto.EmgPlotVisibleDto;
import com.ruoyi.emg.domain.dto.EmgPlotZindexDto;
import com.ruoyi.emg.domain.entity.EmgPlot;
import com.ruoyi.emg.domain.entity.EmgPlotPerm;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgMemberPerm;
import com.ruoyi.emg.domain.enums.EmgPlotGrantPerm;
import com.ruoyi.emg.domain.enums.EmgPlotGrantTarget;
import com.ruoyi.emg.domain.enums.EmgPlotOpType;
import com.ruoyi.emg.domain.enums.EmgPlotPermScope;
import com.ruoyi.emg.domain.enums.EmgPlotType;
import com.ruoyi.emg.domain.enums.EmgWsMessageType;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgPlotBatchPermVo;
import com.ruoyi.emg.domain.vo.EmgPlotCardVo;
import com.ruoyi.emg.domain.vo.EmgPlotCursorVo;
import com.ruoyi.emg.domain.vo.EmgPlotExportVo;
import com.ruoyi.emg.domain.vo.EmgPlotImportFailureVo;
import com.ruoyi.emg.domain.vo.EmgPlotImportVo;
import com.ruoyi.emg.domain.vo.EmgPlotLockVo;
import com.ruoyi.emg.domain.vo.EmgPlotPageVo;
import com.ruoyi.emg.domain.vo.EmgPlotPermEntryVo;
import com.ruoyi.emg.domain.vo.EmgPlotPermVo;
import com.ruoyi.emg.domain.vo.EmgPlotVo;
import com.ruoyi.emg.domain.vo.EmgPlotVisibleVo;
import com.ruoyi.emg.domain.vo.EmgPlotWriteVo;
import com.ruoyi.emg.domain.vo.EmgPlotZindexVo;
import com.ruoyi.emg.log.EmgRoomEventService;
import com.ruoyi.emg.mapper.EmgPlotMapper;
import com.ruoyi.emg.mapper.EmgPlotPermMapper;
import com.ruoyi.emg.security.EmgRoomAccessGuard;
import com.ruoyi.emg.service.spi.EmgTaskSpiAdapter;
import com.ruoyi.gis.spi.dto.TaskSubmitCmd;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 标绘域服务实现（API-E301—E312）。
 *
 * <p>依据：详设 V1.0 §6.5 表 6-8/6-9/6-10、§8.4 表 8-4/8-5、§5.5 表 5-6/5-7，
 * 业务方案 §5.4 表 5-4、§5.5。实现口径与取舍见 {@link EmgPlotService} 的方法注释，
 * 这里只记录跨方法的决策。</p>
 *
 * <h3>写路径为什么都长一个样</h3>
 * 每个写方法都是同一个骨架：<b>校验房间与成员</b> → <b>读图形并判可见/可编辑/锁定</b> →
 * <b>在事务内改库</b> → <b>经 append 取号写留痕并广播</b>。固定骨架的价值在于：
 * 「有操作必有痕」这件事由结构保证，而不是靠每个方法记得调用 append。
 * 任何一个新写接口照抄骨架即可，漏掉判权或漏掉留痕都会在代码评审时一眼看出来。</p>
 *
 * <h3>广播与留痕是同一个序号，但只有一条消息</h3>
 * 详设 §8.4 表 8-5 步骤 6 写「广播 PLOT_UPDATE 与 LOG_APPEND」，§6.10 又要求
 * 客户端按 seq 去重。若一次写操作发两条消息，它们必须共享同一个 seq——
 * 而客户端会把同 seq 的第二条当成重复丢弃；若给第二条单独取号，则一次操作产生两条留痕，
 * 回放里会出现重复的图形行。本实现的口径是：<b>一次写操作 = 一条留痕 = 一条领域消息</b>，
 * append 自动在载荷里注入 logId 与 seq，客户端收到领域消息即可追加时间轴；
 * 独立的 LOG_APPEND 只用于补拉/回放中没有领域类型的留痕行（成员、房间事件），
 * 这一口径与 P2 的 {@code EmgWsMessageType#fromOpType} 回退逻辑一致。</p>
 *
 * <h3>1 秒内多次移动的合并窗口为什么没有做</h3>
 * 业务方案 §5.4 要求「同一图形 1 秒内多次 MOVE 合并为一条并记录起止位置」，
 * 而详设 §8.4 末段写「窗口内只广播最终态，留痕仍逐条写入」。两者不可同时满足：
 * 留痕不可改不可删（§5.4 关键规则），合并意味着回头改上一条留痕；
 * 而只压广播不压留痕又需要一个「窗口结束时补发最终态」的定时器，
 * 否则最后一条移动可能永远不广播。本实现取详设口径：<b>逐条留痕、逐条广播</b>。
 * 拖动风暴的真正来源是「拖动过程中每帧都发请求」，前端在松手后只提交一次即可
 * （§8.4 末段前半句），服务端不需要再叠一层窗口。</p>
 *
 * <h3>导入为什么主流程不加事务</h3>
 * 导入是唯一允许「部分成功」的标绘操作：每 200 条一个事务（{@link EmgPlotImportChunkWriter}），
 * 失败条目退化为逐条重试，其余条目不受影响。主流程若标 {@code @Transactional}，
 * 整份文件会变成一个长事务，分批提交就失去意义。</p>
 *
 * @author 项目实施组
 */
@Service
public class EmgPlotServiceImpl implements EmgPlotService {

    private static final Logger log = LoggerFactory.getLogger(EmgPlotServiceImpl.class);

    /** 分页硬上限，与详设 §6.1 分页约定一致 */
    private static final int MAX_PAGE_SIZE = 200;

    /** 层级批量上限（业务方案表 5-7「重排粒度单次不超过 200 条」） */
    private static final int MAX_ZINDEX_BATCH = 200;

    /** 批量授权上限（详设表 6-9 E309「1 至 500 个」） */
    private static final int MAX_PERM_BATCH = 500;

    /** 默认层级 */
    private static final int DEFAULT_ZINDEX = 100;

    /** 导入分批大小（详设 §6.5「每 200 条提交一次」） */
    private static final int IMPORT_CHUNK_SIZE = 200;

    /** 导出任务类型（平台侧任务枚举名；平台未定义 EMG 前缀时按约定扩展） */
    private static final String DEFAULT_EXPORT_TASK_TYPE = "EMG_PLOT_EXPORT";

    private final EmgPlotMapper plotMapper;
    private final EmgPlotPermMapper permMapper;
    private final EmgRoomLookup roomLookup;
    private final EmgRoomAccessGuard accessGuard;
    private final EmgRoomEventService eventService;
    private final EmgPlotGeoJsonValidator geoValidator;
    private final EmgPlotPermEvaluator permEvaluator;
    private final EmgPlotAudienceResolver audienceResolver;
    private final EmgPlotImportParser importParser;
    private final EmgPlotImportChunkWriter importWriter;
    private final EmgTaskSpiAdapter taskSpiAdapter;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<EmgPlotCardResolver> cardResolverProvider;
    private final int maxPlotsPerRoom;
    private final long importMaxBytes;
    private final String exportTaskType;

    /**
     * 构造标绘服务。
     *
     * @param plotMapper           图形 Mapper
     * @param permMapper           图形授权 Mapper
     * @param roomLookup           房间读取原语
     * @param accessGuard          房间准入与席位判权
     * @param eventService         事件服务（唯一取号 + 留痕 + 广播入口）
     * @param geoValidator         几何校验器
     * @param permEvaluator        图形级权限判定
     * @param audienceResolver     受限图形受众解析
     * @param importParser         导入解析器
     * @param importWriter         导入分块写入器
     * @param taskSpiAdapter       异步任务适配器（SPI-09）
     * @param objectMapper         JSON 序列化器
     * @param cardResolverProvider 卡片渲染提供者（P4 装配），可缺失
     * @param maxPlotsPerRoom      单房间图形上限，默认 5000
     * @param importMaxBytes       导入文件大小上限，默认 5MB
     * @param exportTaskType       导出任务类型名
     */
    public EmgPlotServiceImpl(EmgPlotMapper plotMapper, EmgPlotPermMapper permMapper, EmgRoomLookup roomLookup,
                              EmgRoomAccessGuard accessGuard, EmgRoomEventService eventService,
                              EmgPlotGeoJsonValidator geoValidator, EmgPlotPermEvaluator permEvaluator,
                              EmgPlotAudienceResolver audienceResolver, EmgPlotImportParser importParser,
                              EmgPlotImportChunkWriter importWriter, EmgTaskSpiAdapter taskSpiAdapter,
                              ObjectMapper objectMapper,
                              ObjectProvider<EmgPlotCardResolver> cardResolverProvider,
                              @Value("${emg.plot.max-per-room:5000}") int maxPlotsPerRoom,
                              @Value("${emg.plot.import-max-bytes:5242880}") long importMaxBytes,
                              @Value("${emg.plot.export-task-type:" + DEFAULT_EXPORT_TASK_TYPE + "}")
                              String exportTaskType) {
        this.plotMapper = plotMapper;
        this.permMapper = permMapper;
        this.roomLookup = roomLookup;
        this.accessGuard = accessGuard;
        this.eventService = eventService;
        this.geoValidator = geoValidator;
        this.permEvaluator = permEvaluator;
        this.audienceResolver = audienceResolver;
        this.importParser = importParser;
        this.importWriter = importWriter;
        this.taskSpiAdapter = taskSpiAdapter;
        this.objectMapper = objectMapper;
        this.cardResolverProvider = cardResolverProvider;
        this.maxPlotsPerRoom = maxPlotsPerRoom;
        this.importMaxBytes = importMaxBytes;
        this.exportTaskType = exportTaskType;
    }

    /**
     * 图形键集分页（E301）。
     *
     * @param roomNo     房间号
     * @param lastZindex 游标层级
     * @param lastPlotId 游标主键
     * @param bbox       四至过滤
     * @param pageSize   每页条数
     * @param userId     查看者
     * @return 分页结果
     */
    @Override
    public EmgPlotPageVo page(String roomNo, Integer lastZindex, UUID lastPlotId, List<Double> bbox,
                              Integer pageSize, Long userId) {
        int size = normalizePageSize(pageSize);
        boolean hasZindex = lastZindex != null;
        boolean hasPlotId = lastPlotId != null;
        if (hasZindex != hasPlotId) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID,
                    "lastZindex 与 lastPlotId 必须成对出现");
        }
        List<Double> normalizedBbox = normalizeBbox(bbox);
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireReadable(room, me);
        // 多取一条判断 hasMore，避免再发一次 count
        boolean owner = accessGuard.isOwner(room, userId);
        List<EmgPlot> rows = EmgDataSourceContext.runOnSlave(() -> plotMapper.selectKeysetPage(
                room.getRoomId(), lastZindex, lastPlotId == null ? null : lastPlotId.toString(),
                normalizedBbox, userId, me.getDeptId(), owner, size + 1));
        boolean hasMore = rows.size() > size;
        if (hasMore) {
            rows = new ArrayList<>(rows.subList(0, size));
        }
        List<EmgPlotVo> vos = new ArrayList<>(rows.size());
        for (EmgPlot plot : rows) {
            vos.add(toVo(plot));
        }
        EmgPlotCursorVo next = hasMore && !rows.isEmpty()
                ? new EmgPlotCursorVo(rows.get(rows.size() - 1).getZindex(),
                        rows.get(rows.size() - 1).getPlotId())
                : null;
        return new EmgPlotPageVo(List.copyOf(vos), next, hasMore);
    }

    /**
     * 新增图形（E302）。
     *
     * <p>图标/文本模板/卡片模板的「是否存在且启用」校验不在本阶段：三张表由 E1_3 在 P4/B2
     * 创建（sql/emg/README.md 的脚本清单），本模块只存 ID。前端从库域接口取到 ID 后再落图，
     * 因此不会引用不存在的模板；若 P4 需要强校验，应在库域提供只读查询后由本方法补一次检查。</p>
     *
     * @param roomNo       房间号
     * @param dto          入参
     * @param userId       操作人
     * @param operatorName 操作人姓名
     * @return 写入结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgPlotWriteVo create(String roomNo, EmgPlotCreateDto dto, Long userId, String operatorName) {
        if (dto == null || dto.plotId() == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "plotId 不能为空");
        }
        EmgPlotType plotType = EmgPlotType.fromCode(dto.plotType())
                .orElseThrow(() -> new EmgBizException(EmgErrorCode.PLOT_TYPE_UNSUPPORTED,
                        "不支持的图形类型：" + dto.plotType()));
        EmgRoom room = requireWritableRoom(roomNo, userId, EmgMemberPerm.PLOT);
        String geomJson = geoValidator.validate(plotType, dto.geom());
        int zindex = normalizeZindex(dto.zindex());
        EmgPlotPermScope scope = parseScope(dto.permScope(), EmgPlotPermScope.PUBLIC);
        long active = EmgDataSourceContext.runOnSlave(() -> plotMapper.countActiveByRoom(room.getRoomId()));
        if (active >= maxPlotsPerRoom) {
            throw new EmgBizException(EmgErrorCode.PLOT_LIMIT_EXCEEDED,
                    "单房间图形数量已达上限 " + maxPlotsPerRoom);
        }
        List<UUID> existing = EmgDataSourceContext.runOnSlave(
                () -> plotMapper.selectExistingPlotIds(room.getRoomId(), List.of(dto.plotId())));
        if (existing != null && !existing.isEmpty()) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_DUPLICATE, "图形已存在，请勿重复提交");
        }
        EmgPlot plot = new EmgPlot();
        plot.setPlotId(dto.plotId());
        plot.setRoomId(room.getRoomId());
        plot.setPlotType(plotType.name());
        plot.setGeom(geomJson);
        plot.setIconId(dto.iconId());
        plot.setTextId(dto.textId());
        plot.setStyle(toJson(dto.style() == null ? Map.of() : dto.style()));
        plot.setZindex(zindex);
        plot.setLocked(false);
        plot.setVisible(true);
        plot.setPermScope(scope.name());
        plot.setCardTplId(dto.cardTplId());
        plot.setVersionNo(1);
        plot.setCreatedBy(userId);
        try {
            EmgDataSourceContext.runOnSlave(() -> plotMapper.insert(plot));
        } catch (DuplicateKeyException e) {
            // 竞态兜底：预检查之后被另一请求插入
            throw new EmgBizException(EmgErrorCode.TRANSPORT_DUPLICATE, "图形已存在，请勿重复提交", e);
        }
        plot.setCreateTime(java.time.OffsetDateTime.now());
        Map<String, Object> snapshot = plotSnapshot(plot);
        Set<Long> audience = audienceResolver.audience(room, plot, List.of());
        long seq = eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(),
                plot.getPlotId(), EmgPlotOpType.CREATE, userId, operatorName, null, toJson(snapshot),
                EmgWsMessageType.PLOT_ADD, Map.of("plot", snapshot), audience));
        log.info("新增图形：roomNo={}, plotId={}, type={}, seq={}", roomNo, plot.getPlotId(), plotType, seq);
        return new EmgPlotWriteVo(plot.getPlotId(), plot.getVersionNo(), seq);
    }

    /**
     * 修改图形（E303）。
     *
     * @param roomNo       房间号
     * @param plotId       图形 UUID
     * @param dto          入参
     * @param userId       操作人
     * @param operatorName 操作人姓名
     * @return 写入结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgPlotWriteVo update(String roomNo, UUID plotId, EmgPlotUpdateDto dto, Long userId,
                                 String operatorName) {
        if (plotId == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "plotId 不能为空");
        }
        if (dto == null || dto.versionNo() == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "versionNo 不能为空");
        }
        EmgRoom room = requireWritableRoom(roomNo, userId, EmgMemberPerm.PLOT);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        EmgPlot current = requireVisiblePlot(room, me, plotId, userId);
        List<EmgPlotPerm> grants = EmgDataSourceContext.runOnSlave(
                () -> permMapper.selectByPlotId(plotId));
        requireEditable(room, me, current, userId, grants);
        assertVersion(current, dto.versionNo());
        Map<String, Object> patch = new LinkedHashMap<>();
        Map<String, Object> before = new LinkedHashMap<>();
        EmgPlot update = new EmgPlot();
        update.setPlotId(plotId);
        update.setRoomId(room.getRoomId());
        update.setVersionNo(dto.versionNo());
        boolean geometryChanged = false;
        if (dto.plotType() != null) {
            EmgPlotType type = EmgPlotType.fromCode(dto.plotType())
                    .orElseThrow(() -> new EmgBizException(EmgErrorCode.PLOT_TYPE_UNSUPPORTED,
                            "不支持的图形类型：" + dto.plotType()));
            if (!type.name().equals(current.getPlotType())) {
                before.put("plotType", current.getPlotType());
                patch.put("plotType", type.name());
                update.setPlotType(type.name());
                if (dto.geom() == null) {
                    // 只改类型不改几何时，原几何必须符合新类型，否则落库后前端无法渲染
                    geoValidator.validate(type, readJson(current.getGeom()));
                }
            }
        }
        if (dto.geom() != null) {
            EmgPlotType type = EmgPlotType.fromCode(update.getPlotType() == null
                    ? current.getPlotType() : update.getPlotType()).orElse(EmgPlotType.ICON);
            String geomJson = geoValidator.validate(type, dto.geom());
            JsonNode currentGeom = readJson(current.getGeom());
            JsonNode newGeom = readJson(geomJson);
            if (!currentGeom.equals(newGeom)) {
                before.put("geom", currentGeom);
                patch.put("geom", newGeom);
                update.setGeom(geomJson);
                geometryChanged = true;
            }
        }
        if (dto.style() != null) {
            JsonNode newStyle = readJson(toJson(dto.style()));
            JsonNode oldStyle = readJson(current.getStyle());
            if (!newStyle.equals(oldStyle)) {
                before.put("style", oldStyle);
                patch.put("style", newStyle);
                update.setStyle(toJson(dto.style()));
            }
        }
        if (dto.iconId() != null && !dto.iconId().equals(current.getIconId())) {
            before.put("iconId", current.getIconId());
            patch.put("iconId", dto.iconId());
            update.setIconId(dto.iconId());
        }
        if (dto.textId() != null && !dto.textId().equals(current.getTextId())) {
            before.put("textId", current.getTextId());
            patch.put("textId", dto.textId());
            update.setTextId(dto.textId());
        }
        if (dto.permScope() != null) {
            EmgPlotPermScope scope = parseScope(dto.permScope(), null);
            if (!scope.name().equals(current.getPermScope())) {
                before.put("permScope", current.getPermScope());
                patch.put("permScope", scope.name());
                update.setPermScope(scope.name());
            }
        }
        if (dto.cardTplId() != null && !dto.cardTplId().equals(current.getCardTplId())) {
            before.put("cardTplId", current.getCardTplId());
            patch.put("cardTplId", dto.cardTplId());
            update.setCardTplId(dto.cardTplId());
        }
        if (patch.isEmpty()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "没有需要修改的字段");
        }
        int updated = EmgDataSourceContext.runOnSlave(
                () -> plotMapper.updateContentSelective(update, dto.versionNo()));
        if (updated == 0) {
            EmgPlot latest = EmgDataSourceContext.runOnSlave(
                    () -> plotMapper.selectByRoomAndPlot(room.getRoomId(), plotId));
            if (latest == null) {
                throw new EmgBizException(EmgErrorCode.PLOT_NOT_FOUND);
            }
            throw versionConflict(latest);
        }
        int newVersion = dto.versionNo() + 1;
        EmgPlotOpType opType = geometryChanged && patch.size() == 1 ? EmgPlotOpType.MOVE : EmgPlotOpType.UPDATE;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("plotId", plotId.toString());
        payload.put("patch", patch);
        payload.put("versionNo", newVersion);
        Set<Long> audience = audienceResolver.audience(room, current, grants);
        long seq = eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), plotId,
                opType, userId, operatorName, toJson(before), toJson(patch),
                EmgWsMessageType.PLOT_UPDATE, payload, audience));
        log.info("修改图形：roomNo={}, plotId={}, op={}, version={}, seq={}",
                roomNo, plotId, opType, newVersion, seq);
        return new EmgPlotWriteVo(plotId, newVersion, seq);
    }

    /**
     * 删除图形（E304）。
     *
     * @param roomNo       房间号
     * @param plotId       图形 UUID
     * @param userId       操作人
     * @param operatorName 操作人姓名
     * @return 删除事件序号
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public long delete(String roomNo, UUID plotId, Long userId, String operatorName) {
        EmgRoom room = requireWritableRoom(roomNo, userId, EmgMemberPerm.EDIT);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        EmgPlot plot = requireVisiblePlot(room, me, plotId, userId);
        List<EmgPlotPerm> grants = EmgDataSourceContext.runOnSlave(() -> permMapper.selectByPlotId(plotId));
        requireLockBypass(room, plot, userId, me, grants);
        Set<Long> audience = audienceResolver.audience(room, plot, grants);
        int deleted = EmgDataSourceContext.runOnSlave(() -> {
            // 先删授权再逻辑删图形：重建同一 UUID 时不继承旧授权（UUID 由前端生成）
            permMapper.deleteByPlotId(plotId);
            return plotMapper.markDeleted(room.getRoomId(), plotId);
        });
        if (deleted == 0) {
            throw new EmgBizException(EmgErrorCode.PLOT_NOT_FOUND);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("plotId", plotId.toString());
        long seq = eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), plotId,
                EmgPlotOpType.DELETE, userId, operatorName, toJson(plotSnapshot(plot)), null,
                EmgWsMessageType.PLOT_DELETE, payload, audience));
        log.info("删除图形：roomNo={}, plotId={}, seq={}", roomNo, plotId, seq);
        return seq;
    }

    /**
     * 视图级显隐（E305）。
     *
     * <p>不改 emg_plot.visible：显隐是视图级共享状态，刷新后恢复默认可见（F7-04）；
     * 落库会让「隐藏」变成永久属性，与「不删除、不修改图形」冲突。锁定与显隐相互独立
     * （F7-04 关键规则），因此这里<b>不</b>做图形锁判定。</p>
     *
     * <p><b>留痕的前后快照口径</b>：显隐状态由各席位本地维护、服务端不持有权威值，
     * 因此 before 记「目标状态的反转」、after 记「目标状态」，只表达本次 HIDE/SHOW 的语义，
     * 不能当作可回滚的旧值使用。真正的初始可见性以 emg_plot.visible（默认可见）为准。</p>
     *
     * @param roomNo       房间号
     * @param plotId       图形 UUID
     * @param dto          入参
     * @param userId       操作人
     * @param operatorName 操作人姓名
     * @return 目标状态与序号
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgPlotVisibleVo setVisible(String roomNo, UUID plotId, EmgPlotVisibleDto dto, Long userId,
                                       String operatorName) {
        if (dto == null || dto.visible() == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "visible 不能为空");
        }
        EmgRoom room = requireWritableRoom(roomNo, userId, EmgMemberPerm.PLOT);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        EmgPlot plot = requireVisiblePlot(room, me, plotId, userId);
        List<EmgPlotPerm> grants = EmgDataSourceContext.runOnSlave(() -> permMapper.selectByPlotId(plotId));
        if (!canEditPlot(room, plot, userId, me, grants)) {
            throw new EmgBizException(EmgErrorCode.PLOT_EDIT_DENIED);
        }
        boolean visible = dto.visible();
        Map<String, Object> before = Map.of("visible", !visible);
        Map<String, Object> after = Map.of("visible", visible);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("plotId", plotId.toString());
        payload.put("visible", visible);
        payload.put("userId", userId);
        Set<Long> audience = audienceResolver.audience(room, plot, grants);
        long seq = eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), plotId,
                visible ? EmgPlotOpType.SHOW : EmgPlotOpType.HIDE, userId, operatorName,
                toJson(before), toJson(after), EmgWsMessageType.PLOT_VISIBLE, payload, audience));
        return new EmgPlotVisibleVo(plotId, visible, seq);
    }

    /**
     * 锁定或解锁（E306）。
     *
     * @param roomNo       房间号
     * @param plotId       图形 UUID
     * @param dto          入参
     * @param userId       操作人
     * @param operatorName 操作人姓名
     * @return 目标状态与序号
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgPlotLockVo setLocked(String roomNo, UUID plotId, EmgPlotLockDto dto, Long userId,
                                   String operatorName) {
        if (dto == null || dto.locked() == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "locked 不能为空");
        }
        EmgRoom room = requireWritableRoom(roomNo, userId, EmgMemberPerm.PLOT);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        EmgPlot plot = requireVisiblePlot(room, me, plotId, userId);
        List<EmgPlotPerm> grants = EmgDataSourceContext.runOnSlave(() -> permMapper.selectByPlotId(plotId));
        // 已经是目标状态也照常走一遍：前端重复点击应当是幂等的，但「谁在什么时候锁过」
        // 仍要出现在时间轴上（F7-03 的取证价值大于日志去重）。
        requireLockBypass(room, plot, userId, me, grants);
        boolean locked = dto.locked();
        EmgDataSourceContext.runOnSlave(() -> plotMapper.updateLocked(room.getRoomId(), plotId, locked));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("plotId", plotId.toString());
        payload.put("locked", locked);
        Set<Long> audience = audienceResolver.audience(room, plot, grants);
        long seq = eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), plotId,
                locked ? EmgPlotOpType.LOCK : EmgPlotOpType.UNLOCK, userId, operatorName,
                toJson(Map.of("locked", Boolean.TRUE.equals(plot.getLocked()))),
                toJson(Map.of("locked", locked)), EmgWsMessageType.PLOT_LOCK, payload, audience));
        return new EmgPlotLockVo(plotId, locked, seq);
    }

    /**
     * 批量层级调整（E307）。
     *
     * @param roomNo       房间号
     * @param dto          入参
     * @param userId       操作人
     * @param operatorName 操作人姓名
     * @return 应用后的层级与序号
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgPlotZindexVo reorder(String roomNo, EmgPlotZindexDto dto, Long userId, String operatorName) {
        if (dto == null || dto.items() == null || dto.items().isEmpty()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "items 不能为空");
        }
        if (dto.items().size() > MAX_ZINDEX_BATCH) {
            throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE,
                    "单次层级调整不得超过 " + MAX_ZINDEX_BATCH + " 条");
        }
        EmgRoom room = requireWritableRoom(roomNo, userId, EmgMemberPerm.PLOT);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        List<UUID> plotIds = dto.items().stream().map(EmgPlotZindexDto.EmgPlotZindexItem::plotId).toList();
        if (plotIds.contains(null)) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "plotId 不能为空");
        }
        if (new HashSet<>(plotIds).size() != plotIds.size()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "items 中存在重复 plotId");
        }
        List<EmgPlot> plots = EmgDataSourceContext.runOnSlave(
                () -> plotMapper.selectByRoomAndPlots(room.getRoomId(), plotIds));
        Map<UUID, EmgPlot> byId = new HashMap<>();
        for (EmgPlot plot : plots) {
            byId.put(plot.getPlotId(), plot);
        }
        Map<UUID, List<EmgPlotPerm>> grantsByPlot = loadGrants(plotIds);
        List<Map<String, Object>> beforeItems = new ArrayList<>();
        List<Map<String, Object>> afterItems = new ArrayList<>();
        for (EmgPlotZindexDto.EmgPlotZindexItem item : dto.items()) {
            EmgPlot plot = byId.get(item.plotId());
            if (plot == null) {
                throw new EmgBizException(EmgErrorCode.PLOT_NOT_FOUND, "图形不存在或已删除：" + item.plotId());
            }
            requireEditable(room, me, plot, userId, grantsByPlot.get(item.plotId()));
            if (item.zindex() == null || item.zindex() < 0 || item.zindex() > 9999) {
                throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE,
                        "zindex 必须在 0—9999 之间：" + item.plotId());
            }
            beforeItems.add(Map.of("plotId", item.plotId().toString(), "zindex", plot.getZindex()));
            afterItems.add(Map.of("plotId", item.plotId().toString(), "zindex", item.zindex()));
            EmgDataSourceContext.runOnSlave(
                    () -> plotMapper.updateZindex(room.getRoomId(), item.plotId(), item.zindex()));
        }
        Set<Long> audience = audienceResolver.unionAudience(room, plots, grantsByPlot);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("items", afterItems);
        long seq = eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), null,
                EmgPlotOpType.ZINDEX, userId, operatorName,
                toJson(Map.of("items", beforeItems)), toJson(Map.of("items", afterItems)),
                EmgWsMessageType.PLOT_ZINDEX, payload, audience));
        List<EmgPlotZindexVo.Item> result = new ArrayList<>(afterItems.size());
        for (Map<String, Object> item : afterItems) {
            result.add(new EmgPlotZindexVo.Item(UUID.fromString((String) item.get("plotId")),
                    (Integer) item.get("zindex")));
        }
        return new EmgPlotZindexVo(List.copyOf(result), seq);
    }

    /**
     * 单图形权限（E308）。
     *
     * @param roomNo       房间号
     * @param plotId       图形 UUID
     * @param dto          入参
     * @param userId       操作人
     * @param operatorName 操作人姓名
     * @return 变更后的授权列表与序号
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgPlotPermVo setPerm(String roomNo, UUID plotId, EmgPlotPermDto dto, Long userId,
                                 String operatorName) {
        if (dto == null || dto.perms() == null || dto.perms().isEmpty()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "perms 不能为空");
        }
        EmgRoom room = requireWritableRoom(roomNo, userId, EmgMemberPerm.EDIT);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        EmgPlot plot = requireVisiblePlot(room, me, plotId, userId);
        List<EmgPlotPerm> beforeGrants = EmgDataSourceContext.runOnSlave(
                () -> permMapper.selectByPlotId(plotId));
        applyPermItems(plotId, dto.perms());
        List<EmgPlotPerm> afterGrants = EmgDataSourceContext.runOnSlave(
                () -> permMapper.selectByPlotId(plotId));
        Set<Long> beforeAudience = audienceResolver.audience(room, plot, beforeGrants);
        Set<Long> afterAudience = audienceResolver.audience(room, plot, afterGrants);
        Set<Long> audience = audienceResolver.merge(beforeAudience, afterAudience);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("plotId", plotId.toString());
        payload.put("patch", Map.of("permScope", plot.getPermScope(),
                "perms", toPermEntries(afterGrants)));
        payload.put("versionNo", plot.getVersionNo());
        long seq = eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), plotId,
                EmgPlotOpType.PERM, userId, operatorName, toJson(toPermEntries(beforeGrants)),
                toJson(toPermEntries(afterGrants)), EmgWsMessageType.PLOT_UPDATE, payload, audience));
        return new EmgPlotPermVo(plotId, toPermEntries(afterGrants), seq);
    }

    /**
     * 批量图形权限（E309）。
     *
     * @param roomNo       房间号
     * @param dto          入参
     * @param userId       操作人
     * @param operatorName 操作人姓名
     * @return 批量结果与序号
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgPlotBatchPermVo batchPerm(String roomNo, EmgPlotBatchPermDto dto, Long userId,
                                        String operatorName) {
        if (dto == null || dto.plotIds() == null || dto.plotIds().isEmpty()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "plotIds 不能为空");
        }
        if (dto.plotIds().size() > MAX_PERM_BATCH) {
            throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE,
                    "单次批量授权不得超过 " + MAX_PERM_BATCH + " 个图形");
        }
        if (dto.perms() == null || dto.perms().isEmpty()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "perms 不能为空");
        }
        EmgRoom room = requireWritableRoom(roomNo, userId, EmgMemberPerm.EDIT);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        List<UUID> plotIds = dto.plotIds();
        if (new HashSet<>(plotIds).size() != plotIds.size()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "plotIds 存在重复项");
        }
        List<EmgPlot> plots = EmgDataSourceContext.runOnSlave(
                () -> plotMapper.selectByRoomAndPlots(room.getRoomId(), plotIds));
        if (plots.size() != plotIds.size()) {
            throw new EmgBizException(EmgErrorCode.PLOT_NOT_FOUND, "存在不存在或已删除的图形");
        }
        Map<UUID, List<EmgPlotPerm>> beforeGrants = loadGrants(plotIds);
        int affected = 0;
        for (EmgPlot plot : plots) {
            if (!canEditPlot(room, plot, userId, me, beforeGrants.get(plot.getPlotId()))) {
                throw new EmgBizException(EmgErrorCode.PLOT_EDIT_DENIED, "无编辑权限：" + plot.getPlotId());
            }
            affected += applyPermItems(plot.getPlotId(), dto.perms());
        }
        Map<UUID, List<EmgPlotPerm>> afterGrants = loadGrants(plotIds);
        Set<Long> audience = audienceResolver.merge(
                audienceResolver.unionAudience(room, plots, beforeGrants),
                audienceResolver.unionAudience(room, plots, afterGrants));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("plotIds", plotIds.stream().map(UUID::toString).toList());
        payload.put("patch", Map.of("perms", toPermEntriesFromItems(dto.perms())));
        long seq = eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), null,
                EmgPlotOpType.PERM, userId, operatorName, toJson(flattenGrants(beforeGrants)),
                toJson(flattenGrants(afterGrants)), EmgWsMessageType.PLOT_UPDATE, payload, audience));
        return new EmgPlotBatchPermVo(plotIds, toPermEntriesFromItems(dto.perms()), affected, seq);
    }

    /**
     * 卡片渲染数据（E310）。
     *
     * @param roomNo 房间号
     * @param plotId 图形 UUID
     * @param userId 查看者
     * @return 卡片数据
     */
    @Override
    public EmgPlotCardVo card(String roomNo, UUID plotId, Long userId) {
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireReadable(room, me);
        EmgPlot plot = requireVisiblePlot(room, me, plotId, userId);
        if (plot.getCardTplId() == null) {
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "该图形未绑定卡片模板");
        }
        EmgPlotCardResolver resolver = cardResolverProvider == null ? null : cardResolverProvider.getIfAvailable();
        if (resolver == null) {
            // P4 装配模板能力前，E310 按 6114 处理：不伪造空卡片，避免前端把「没有数据」当「模板为空」
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "卡片模板能力尚未装配");
        }
        EmgPlotCardVo card = resolver.resolve(plot, userId);
        if (card == null) {
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "卡片模板不存在或不可见");
        }
        return card;
    }

    /**
     * 导入图形（E311）。
     *
     * @param roomNo       房间号
     * @param file         上传文件
     * @param userId       操作人
     * @param operatorName 操作人姓名
     * @return 导入结果
     */
    @Override
    public EmgPlotImportVo importPlots(String roomNo, MultipartFile file, Long userId, String operatorName) {
        if (file == null || file.isEmpty()) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "导入文件不能为空");
        }
        if (file.getSize() > importMaxBytes) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID,
                    "导入文件不得超过 " + importMaxBytes + " 字节");
        }
        EmgRoom room = requireWritableRoom(roomNo, userId, EmgMemberPerm.PLOT);
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "读取导入文件失败", e);
        }
        EmgPlotImportParser.EmgPlotImportParseResult parsed = importParser.parse(content, file.getOriginalFilename());
        List<EmgPlotImportFailureVo> failures = new ArrayList<>(parsed.failures());
        long active = EmgDataSourceContext.runOnSlave(() -> plotMapper.countActiveByRoom(room.getRoomId()));
        List<EmgPlotImportChunkWriter.ImportRow> rows = new ArrayList<>(parsed.items().size());
        List<EmgPlot> preparedPlots = new ArrayList<>(parsed.items().size());
        Set<UUID> seen = new HashSet<>();
        for (EmgPlotImportParser.EmgPlotImportItem item : parsed.items()) {
            EmgPlotCreateDto dto = item.dto();
            try {
                if (!seen.add(dto.plotId())) {
                    throw new IllegalArgumentException("plotId 在文件内重复：" + dto.plotId());
                }
                EmgPlot plot = buildImportPlot(room, dto, userId);
                if (active + preparedPlots.size() >= maxPlotsPerRoom) {
                    throw new IllegalArgumentException("单房间图形数量已达上限 " + maxPlotsPerRoom);
                }
                Map<String, Object> snapshot = plotSnapshot(plot);
                rows.add(new EmgPlotImportChunkWriter.ImportRow(plot, toJson(snapshot)));
                preparedPlots.add(plot);
            } catch (EmgBizException e) {
                failures.add(new EmgPlotImportFailureVo(item.index(), dto.plotId(), e.resolveMessage()));
            } catch (IllegalArgumentException e) {
                failures.add(new EmgPlotImportFailureVo(item.index(), dto.plotId(), e.getMessage()));
            }
        }
        List<EmgPlotImportChunkWriter.ImportRow> written = new ArrayList<>(rows.size());
        Set<UUID> existing = new HashSet<>(EmgDataSourceContext.runOnSlave(
                () -> plotMapper.selectExistingPlotIds(room.getRoomId(), rows.stream()
                        .map(row -> row.plot().getPlotId()).toList())));
        for (EmgPlotImportChunkWriter.ImportRow row : rows) {
            if (existing.contains(row.plot().getPlotId())) {
                failures.add(new EmgPlotImportFailureVo(indexOf(parsed, row.plot().getPlotId()),
                        row.plot().getPlotId(), "图形已存在，请勿重复提交"));
            } else {
                written.add(row);
            }
        }
        int success = 0;
        List<EmgPlotImportChunkWriter.ImportRow> succeeded = new ArrayList<>(written.size());
        for (int from = 0; from < written.size(); from += IMPORT_CHUNK_SIZE) {
            List<EmgPlotImportChunkWriter.ImportRow> chunk =
                    written.subList(from, Math.min(from + IMPORT_CHUNK_SIZE, written.size()));
            try {
                importWriter.insertChunk(room, chunk, userId, operatorName);
                success += chunk.size();
                succeeded.addAll(chunk);
            } catch (RuntimeException chunkFailure) {
                log.warn("导入分批写入失败，退化为逐条写入：roomNo={}, size={}, cause={}",
                        roomNo, chunk.size(), chunkFailure.getMessage());
                for (EmgPlotImportChunkWriter.ImportRow row : chunk) {
                    try {
                        importWriter.insertOne(room, row, userId, operatorName);
                        success++;
                        succeeded.add(row);
                    } catch (RuntimeException singleFailure) {
                        failures.add(new EmgPlotImportFailureVo(
                                indexOf(parsed, row.plot().getPlotId()), row.plot().getPlotId(),
                                singleFailure.getMessage() == null ? "写入失败" : singleFailure.getMessage()));
                    }
                }
            }
        }
        long seq = 0L;
        if (success > 0) {
            List<Map<String, Object>> summary = new ArrayList<>(succeeded.size());
            for (EmgPlotImportChunkWriter.ImportRow row : succeeded) {
                summary.add(Map.of("plotId", row.plot().getPlotId().toString(),
                        "plotType", row.plot().getPlotType(),
                        "zindex", row.plot().getZindex(),
                        "versionNo", row.plot().getVersionNo()));
            }
            List<EmgPlot> succeededPlots = succeeded.stream()
                    .map(EmgPlotImportChunkWriter.ImportRow::plot).toList();
            // 受众只按「真正写入成功」的图形算：失败条目已被丢弃或回滚，
            // 把它们算进受众会扩大受限图形的投递范围。
            Set<Long> audience = audienceResolver.unionAudience(room, succeededPlots, Map.of());
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("items", summary);
            payload.put("successCount", success);
            seq = eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), null,
                    EmgPlotOpType.CREATE, userId, operatorName, null,
                    toJson(Map.of("items", summary)), EmgWsMessageType.PLOT_ADD, payload, audience));
        }
        log.info("导入图形完成：roomNo={}, success={}, failed={}, seq={}", roomNo, success,
                failures.size(), seq);
        failures.sort(java.util.Comparator.comparingInt(EmgPlotImportFailureVo::index));
        return new EmgPlotImportVo(success, List.copyOf(failures), seq);
    }

    /**
     * 异步导出图形（E312）。
     *
     * <p>导出按查看者的图形级权限过滤：无权查看的图形不得出现在导出文件里（与 E301 同口径），
     * 其余可见图形全量导出。任务参数里只放标识与筛选条件，不放图形数据——
     * 任务由平台执行，数据由任务自己按 viewerId/viewerDeptId 去读。</p>
     *
     * @param roomNo 房间号
     * @param userId 操作人
     * @return 任务号
     */
    @Override
    public EmgPlotExportVo export(String roomNo, Long userId) {
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireReadable(room, me);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("roomNo", roomNo);
        params.put("roomId", room.getRoomId());
        params.put("viewerId", userId);
        params.put("viewerDeptId", me.getDeptId());
        params.put("format", "GeoJSON");
        Long taskId = taskSpiAdapter.submit(new TaskSubmitCmd(exportTaskType,
                roomNo + ":" + userId + ":" + System.currentTimeMillis(), params));
        if (taskId == null) {
            throw new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE, "导出任务提交失败");
        }
        log.info("标绘导出任务已提交：roomNo={}, taskId={}", roomNo, taskId);
        return new EmgPlotExportVo(String.valueOf(taskId));
    }

    /* ------------------------------------------------------------------ */
    /* 私有工具                                                            */
    /* ------------------------------------------------------------------ */

    /**
     * 要求房间可写并返回房间。
     *
     * @param roomNo   房间号
     * @param userId   操作人
     * @param required 所需席位权限
     * @return 房间
     */
    private EmgRoom requireWritableRoom(String roomNo, Long userId, EmgMemberPerm required) {
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireWritable(room, me);
        accessGuard.requireOwnerOrPerm(room, me, userId, required);
        return room;
    }

    /**
     * 读取图形并校验对查看者可见。
     *
     * @param room   房间
     * @param member 当前成员
     * @param plotId 图形 UUID
     * @return 图形
     */
    private EmgPlot requireVisiblePlot(EmgRoom room, EmgRoomMember member, UUID plotId, Long userId) {
        if (plotId == null) {
            throw new EmgBizException(EmgErrorCode.PLOT_NOT_FOUND);
        }
        EmgPlot plot = EmgDataSourceContext.runOnSlave(
                () -> plotMapper.selectByRoomAndPlot(room.getRoomId(), plotId));
        if (plot == null) {
            throw new EmgBizException(EmgErrorCode.PLOT_NOT_FOUND);
        }
        List<EmgPlotPerm> grants = EmgDataSourceContext.runOnSlave(() -> permMapper.selectByPlotId(plotId));
        // 房主是房间级兜底角色：即使受限图形没有给房主授权，也必须能看到并处置它，
        // 否则一个「设成 CUSTOM 后忘了授权」的图形会对所有人（含房主）永久不可见。
        if (!accessGuard.isOwner(room, userId)
                && !permEvaluator.canView(plot, userId, member.getDeptId(), grants)) {
            // 图形不存在与不可见统一按 6114：不能通过错误码差异探测受限图形的存在性
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "图形不存在或无权查看");
        }
        return plot;
    }

    /**
     * 要求当前成员可编辑图形（含锁定判定）。
     *
     * @param room   房间
     * @param member 当前成员
     * @param plot   图形
     * @param userId 当前用户
     * @param grants 授权列表
     */
    private void requireEditable(EmgRoom room, EmgRoomMember member, EmgPlot plot, Long userId,
                                 List<EmgPlotPerm> grants) {
        if (!canEditPlot(room, plot, userId, member, grants)) {
            throw new EmgBizException(EmgErrorCode.PLOT_EDIT_DENIED);
        }
        if (Boolean.TRUE.equals(plot.getLocked())
                && !permEvaluator.canBypassLock(plot, room.getOwnerId(), userId, member.getDeptId(), grants)) {
            throw new EmgBizException(EmgErrorCode.PLOT_LOCKED,
                    "图形已被锁定，仅房主与图形 EDIT 授权者可操作");
        }
    }

    /**
     * 判断当前用户能否编辑图形（房主兜底）。
     *
     * <p>房主可编辑房间内全部图形：房间级权限里 EDIT 已包含「可编辑」，而图形级权限不应
     * 反向剥夺房主的管理能力（否则受限图形会被永久冻结）。</p>
     *
     * @param room   房间
     * @param plot   图形
     * @param userId 当前用户
     * @param member 当前成员
     * @param grants 授权列表
     * @return 可编辑返回 true
     */
    private boolean canEditPlot(EmgRoom room, EmgPlot plot, Long userId, EmgRoomMember member,
                                List<EmgPlotPerm> grants) {
        return accessGuard.isOwner(room, userId)
                || permEvaluator.canEdit(plot, userId, member.getDeptId(), grants);
    }

    /**
     * 只校验图形锁（删除时复用；权限已由席位 EDIT 保证）。
     *
     * @param room   房间
     * @param plot   图形
     * @param userId 当前用户
     * @param member 当前成员
     * @param grants 授权列表
     */
    private void requireLockBypass(EmgRoom room, EmgPlot plot, Long userId, EmgRoomMember member,
                                   List<EmgPlotPerm> grants) {
        if (Boolean.TRUE.equals(plot.getLocked())
                && !permEvaluator.canBypassLock(plot, room.getOwnerId(), userId, member.getDeptId(), grants)) {
            throw new EmgBizException(EmgErrorCode.PLOT_LOCKED,
                    "图形已被锁定，仅房主与图形 EDIT 授权者可解锁/删除");
        }
    }

    /**
     * 校验版本号。
     *
     * @param plot    当前图形
     * @param version 客户端版本号
     */
    private void assertVersion(EmgPlot plot, int version) {
        if (plot.getVersionNo() == null || plot.getVersionNo() != version) {
            throw versionConflict(plot);
        }
    }

    /**
     * 构造 6013 版本冲突异常（data 带最新图形内容）。
     *
     * @param latest 库内最新图形
     * @return 异常
     */
    private EmgBizException versionConflict(EmgPlot latest) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("plot", plotSnapshot(latest));
        return new EmgBizException(EmgErrorCode.PLOT_VERSION_CONFLICT,
                "图形已被他人修改，请基于最新版本重试", data);
    }

    /**
     * 解析并应用授权项。
     *
     * @param plotId 图形 UUID
     * @param perms  授权项
     * @return 实际写入/删除的记录数
     */
    private int applyPermItems(UUID plotId, List<EmgPlotPermDto.EmgPlotPermItem> perms) {
        int affected = 0;
        for (EmgPlotPermDto.EmgPlotPermItem item : perms) {
            if (item == null || item.targetId() == null || item.targetType() == null) {
                throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "授权项缺少 targetType/targetId");
            }
            EmgPlotGrantTarget target = EmgPlotGrantTarget.fromCode(item.targetType())
                    .orElseThrow(() -> new EmgBizException(EmgErrorCode.PARAM_INVALID,
                            "授权对象类型非法：" + item.targetType()));
            if (item.perm() == null || item.perm().isBlank()) {
                int removed = EmgDataSourceContext.runOnSlave(
                        () -> permMapper.deleteTarget(plotId, target.name(), item.targetId()));
                if (removed == 0) {
                    throw new EmgBizException(EmgErrorCode.GRANT_NOT_FOUND,
                            "授权记录不存在：" + target + "/" + item.targetId());
                }
                affected += removed;
                continue;
            }
            EmgPlotGrantPerm perm = EmgPlotGrantPerm.fromCode(item.perm())
                    .orElseThrow(() -> new EmgBizException(EmgErrorCode.PARAM_INVALID,
                            "授权等级非法：" + item.perm()));
            EmgPlotPerm grant = new EmgPlotPerm();
            grant.setPlotId(plotId);
            grant.setTargetType(target.name());
            grant.setTargetId(item.targetId());
            grant.setPerm(perm.name());
            EmgDataSourceContext.runOnSlave(() -> permMapper.upsert(grant));
            affected++;
        }
        return affected;
    }

    /**
     * 批量读取授权并按图形分组。
     *
     * @param plotIds 图形 UUID 列表
     * @return 图形 UUID → 授权列表
     */
    private Map<UUID, List<EmgPlotPerm>> loadGrants(List<UUID> plotIds) {
        List<EmgPlotPerm> grants = EmgDataSourceContext.runOnSlave(() -> permMapper.selectByPlotIds(plotIds));
        Map<UUID, List<EmgPlotPerm>> byPlot = new HashMap<>();
        for (UUID plotId : plotIds) {
            byPlot.put(plotId, new ArrayList<>());
        }
        for (EmgPlotPerm grant : grants) {
            byPlot.computeIfAbsent(grant.getPlotId(), key -> new ArrayList<>()).add(grant);
        }
        return byPlot;
    }

    /**
     * 授权列表转出参。
     *
     * @param grants 授权列表
     * @return 出参列表
     */
    private List<EmgPlotPermEntryVo> toPermEntries(List<EmgPlotPerm> grants) {
        List<EmgPlotPermEntryVo> result = new ArrayList<>(grants == null ? 0 : grants.size());
        if (grants != null) {
            for (EmgPlotPerm grant : grants) {
                result.add(new EmgPlotPermEntryVo(grant.getTargetType(), grant.getTargetId(), grant.getPerm()));
            }
        }
        return List.copyOf(result);
    }

    /**
     * 授权列表转出参（来自 DTO）。
     *
     * @param items 授权项
     * @return 出参列表
     */
    private List<EmgPlotPermEntryVo> toPermEntriesFromItems(List<EmgPlotPermDto.EmgPlotPermItem> items) {
        List<EmgPlotPermEntryVo> result = new ArrayList<>();
        for (EmgPlotPermDto.EmgPlotPermItem item : items) {
            if (item.perm() != null && !item.perm().isBlank()) {
                result.add(new EmgPlotPermEntryVo(item.targetType(), item.targetId(), item.perm()));
            }
        }
        return List.copyOf(result);
    }

    /**
     * 把「图形 → 授权」摊平成留痕快照。
     *
     * @param grantsByPlot 图形 UUID → 授权
     * @return 每项含 plotId 与 perms
     */
    private List<Map<String, Object>> flattenGrants(Map<UUID, List<EmgPlotPerm>> grantsByPlot) {
        List<Map<String, Object>> result = new ArrayList<>();
        grantsByPlot.forEach((plotId, grants) -> result.add(Map.of(
                "plotId", plotId.toString(), "perms", toPermEntries(grants))));
        return result;
    }

    /**
     * 构造导入用图形实体。
     *
     * @param room   房间
     * @param dto    创建入参
     * @param userId 创建人
     * @return 图形实体
     */
    private EmgPlot buildImportPlot(EmgRoom room, EmgPlotCreateDto dto, Long userId) {
        EmgPlotType plotType = EmgPlotType.fromCode(dto.plotType())
                .orElseThrow(() -> new EmgBizException(EmgErrorCode.PLOT_TYPE_UNSUPPORTED,
                        "不支持的图形类型：" + dto.plotType()));
        String geomJson = geoValidator.validate(plotType, dto.geom());
        EmgPlot plot = new EmgPlot();
        plot.setPlotId(dto.plotId());
        plot.setRoomId(room.getRoomId());
        plot.setPlotType(plotType.name());
        plot.setGeom(geomJson);
        plot.setIconId(dto.iconId());
        plot.setTextId(dto.textId());
        plot.setStyle(toJson(dto.style() == null ? Map.of() : dto.style()));
        plot.setZindex(normalizeZindex(dto.zindex()));
        plot.setLocked(false);
        plot.setVisible(true);
        plot.setPermScope(parseScope(dto.permScope(), EmgPlotPermScope.PUBLIC).name());
        plot.setCardTplId(dto.cardTplId());
        plot.setVersionNo(1);
        plot.setCreatedBy(userId);
        plot.setCreateTime(java.time.OffsetDateTime.now());
        return plot;
    }

    /**
     * 在解析结果中查找原始下标。
     *
     * @param parsed 解析结果
     * @param plotId 图形 UUID
     * @return 下标；找不到返回 0（不应发生）
     */
    private int indexOf(EmgPlotImportParser.EmgPlotImportParseResult parsed, UUID plotId) {
        for (EmgPlotImportParser.EmgPlotImportItem item : parsed.items()) {
            if (item.dto().plotId().equals(plotId)) {
                return item.index();
            }
        }
        return 0;
    }

    /**
     * 分页大小归一。
     *
     * @param pageSize 入参
     * @return 1—200
     */
    private int normalizePageSize(Integer pageSize) {
        if (pageSize == null) {
            return MAX_PAGE_SIZE;
        }
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID,
                    "pageSize 必须在 1—" + MAX_PAGE_SIZE + " 之间");
        }
        return pageSize;
    }

    /**
     * 四至归一与校验。
     *
     * @param bbox 入参
     * @return 归一后的四至；入参为空返回 null
     */
    private List<Double> normalizeBbox(List<Double> bbox) {
        if (bbox == null || bbox.isEmpty()) {
            return null;
        }
        if (bbox.size() != 4 || bbox.contains(null)) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID,
                    "bbox 必须是 [minX,minY,maxX,maxY] 四个数值");
        }
        for (Double value : bbox) {
            if (!Double.isFinite(value)) {
                throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID, "bbox 含非法数值");
            }
        }
        if (bbox.get(0) >= bbox.get(2) || bbox.get(1) >= bbox.get(3)) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID,
                    "bbox 必须满足 minX<maxX 且 minY<maxY");
        }
        return List.copyOf(bbox);
    }

    /**
     * 层级归一。
     *
     * @param zindex 入参
     * @return 0—9999
     */
    private int normalizeZindex(Integer zindex) {
        if (zindex == null) {
            return DEFAULT_ZINDEX;
        }
        if (zindex < 0 || zindex > 9999) {
            throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE, "zindex 必须在 0—9999 之间");
        }
        return zindex;
    }

    /**
     * 解析权限作用域。
     *
     * @param code     入参
     * @param fallback 为空时的默认值；null 表示必须提供
     * @return 作用域
     */
    private EmgPlotPermScope parseScope(String code, EmgPlotPermScope fallback) {
        if (code == null || code.isBlank()) {
            if (fallback == null) {
                throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "permScope 不能为空");
            }
            return fallback;
        }
        return EmgPlotPermScope.fromCode(code)
                .orElseThrow(() -> new EmgBizException(EmgErrorCode.PARAM_INVALID,
                        "permScope 取值非法：" + code));
    }

    /**
     * 图形实体转出参。
     *
     * @param plot 图形
     * @return 出参
     */
    private EmgPlotVo toVo(EmgPlot plot) {
        return new EmgPlotVo(plot.getPlotId(), plot.getPlotType(), readJson(plot.getGeom()),
                readJson(plot.getStyle()), plot.getIconId(), plot.getTextId(), plot.getZindex(),
                plot.getLocked(), plot.getVisible(), plot.getPermScope(), plot.getCardTplId(),
                plot.getVersionNo(), plot.getCreatedBy(), plot.getCreateTime(), plot.getUpdateTime());
    }

    /**
     * 图形快照（留痕与 6013 数据共用）。
     *
     * @param plot 图形
     * @return 快照 Map
     */
    private Map<String, Object> plotSnapshot(EmgPlot plot) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("plotId", plot.getPlotId() == null ? null : plot.getPlotId().toString());
        snapshot.put("roomId", plot.getRoomId());
        snapshot.put("plotType", plot.getPlotType());
        snapshot.put("geom", readJson(plot.getGeom()));
        snapshot.put("style", readJson(plot.getStyle()));
        snapshot.put("zindex", plot.getZindex());
        snapshot.put("locked", plot.getLocked());
        snapshot.put("visible", plot.getVisible());
        snapshot.put("permScope", plot.getPermScope());
        if (plot.getIconId() != null) {
            snapshot.put("iconId", plot.getIconId());
        }
        if (plot.getTextId() != null) {
            snapshot.put("textId", plot.getTextId());
        }
        if (plot.getCardTplId() != null) {
            snapshot.put("cardTplId", plot.getCardTplId());
        }
        snapshot.put("versionNo", plot.getVersionNo());
        snapshot.put("createdBy", plot.getCreatedBy());
        return snapshot;
    }

    /**
     * JSON 文本转节点。
     *
     * @param json JSON 文本
     * @return 节点；空文本返回 NullNode
     */
    private JsonNode readJson(String json) {
        if (json == null || json.isBlank()) {
            return NullNode.getInstance();
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            log.warn("库内 JSON 解析失败，按空值返回：{}", e.getMessage());
            return NullNode.getInstance();
        }
    }

    /**
     * 对象转 JSON 文本。
     *
     * @param value 对象
     * @return JSON 文本
     */
    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new EmgBizException(EmgErrorCode.SNAPSHOT_OR_TEMPLATE_FAILED, "快照序列化失败", e);
        }
    }
}