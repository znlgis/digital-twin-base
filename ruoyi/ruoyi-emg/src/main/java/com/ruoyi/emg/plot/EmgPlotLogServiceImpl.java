package com.ruoyi.emg.plot;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.ruoyi.emg.collab.EmgDataSourceContext;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.collab.EmgRoomSeqService;
import com.ruoyi.emg.domain.entity.EmgPlotLog;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgPlotOpType;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgPlotExportVo;
import com.ruoyi.emg.domain.vo.EmgPlotLogDetailVo;
import com.ruoyi.emg.domain.vo.EmgPlotLogPageVo;
import com.ruoyi.emg.domain.vo.EmgPlotLogRowVo;
import com.ruoyi.emg.domain.vo.EmgPlotLogStatItemVo;
import com.ruoyi.emg.domain.vo.EmgPlotLogStatVo;
import com.ruoyi.emg.domain.vo.EmgPlotReplayVo;
import com.ruoyi.emg.domain.vo.EmgRoomEventPageVo;
import com.ruoyi.emg.domain.vo.EmgWsEnvelope;
import com.ruoyi.emg.log.EmgEventEnvelopeMapper;
import com.ruoyi.emg.log.EmgRoomEventService;
import com.ruoyi.emg.mapper.EmgRoomEventMapper;
import com.ruoyi.emg.security.EmgRoomAccessGuard;
import com.ruoyi.emg.service.spi.EmgTaskSpiAdapter;
import com.ruoyi.gis.spi.dto.TaskSubmitCmd;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 留痕与回放服务实现（E801—E806）。
 *
 * <p>依据：详设 V1.0 §6.9 表 6-17、§8.5 表 8-6、§4.5 表 4-7，业务方案 §5.4 表 5-4/5-5。
 * 全部读路径都只做两件事：房间/成员可见性校验（复用 P2 的 {@link EmgRoomLookup} 与
 * {@link EmgRoomAccessGuard}）与留痕表查询；没有任何写路径——留痕不可改不可删
 * （§5.4 关键规则），所以本类不提供 update/delete。</p>
 *
 * <h3>为什么回放要返回 base</h3>
 * 回放 = 版本快照底图 + 留痕增量（§8.5）。快照属方案域，B1 通过
 * {@link EmgReplayBaseProvider} 预留装配点：P4 接入后 E804 的响应结构不变，
 * 前端不需要为「有快照/没快照」写两套初始化逻辑。</p>
 *
 * <h3>为什么时间轴直接复用补拉</h3>
 * E802 与补拉在协议上是同一件事（按 seq 键集分页、同信封），唯一差别是权限串
 * （emg:log:list 与 emg:room:query）。复用 append 同源的 pull 实现能保证
 * 「实时 → 补拉 → 时间轴」三处永远等价，这正是 §6.10 想要的效果。</p>
 *
 * @author 项目实施组
 */
@Service
public class EmgPlotLogServiceImpl implements EmgPlotLogService {

    private static final Logger log = LoggerFactory.getLogger(EmgPlotLogServiceImpl.class);

    /** 留痕分页上限，与详设 §6.1 分页约定一致 */
    private static final int MAX_LOG_PAGE_SIZE = 200;

    /** 回放单页上限（§4.5 表 4-7「回放分页每页 500 条」） */
    private static final int MAX_REPLAY_PAGE_SIZE = 500;

    /** 默认回放分页 */
    private static final int DEFAULT_REPLAY_PAGE_SIZE = 500;

    /** 页码上限：offset = (pageNum-1)*pageSize 需要在 int 范围内，1e6×200 仍安全 */
    private static final int MAX_PAGE_NUM = 1_000_000;

    /** 默认导出任务类型 */
    private static final String DEFAULT_EXPORT_TASK_TYPE = "EMG_PLOT_LOG_EXPORT";

    /** 空图底图：P4 的快照提供者装配前，回放从空图开始 */
    private static final Map<String, Object> EMPTY_BASE = Map.of("mode", "EMPTY", "plots", List.of());

    private final EmgRoomLookup roomLookup;
    private final EmgRoomAccessGuard accessGuard;
    private final EmgRoomEventService eventService;
    private final EmgRoomEventMapper eventMapper;
    private final EmgRoomSeqService seqService;
    private final EmgTaskSpiAdapter taskSpiAdapter;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<EmgReplayBaseProvider> replayBaseProvider;
    private final String exportTaskType;

    /**
     * 构造留痕服务。
     *
     * @param roomLookup          房间读取原语
     * @param accessGuard         准入与判权
     * @param eventService        事件服务（时间轴复用补拉）
     * @param eventMapper         留痕 Mapper
     * @param seqService          序号服务（读取房间当前最大序号）
     * @param taskSpiAdapter      异步任务适配器（SPI-09）
     * @param objectMapper        JSON 序列化器
     * @param replayBaseProvider  回放底图提供者（P4 装配），可缺失
     * @param exportTaskType      导出任务类型名
     */
    public EmgPlotLogServiceImpl(EmgRoomLookup roomLookup, EmgRoomAccessGuard accessGuard,
                                 EmgRoomEventService eventService, EmgRoomEventMapper eventMapper,
                                 EmgRoomSeqService seqService, EmgTaskSpiAdapter taskSpiAdapter,
                                 ObjectMapper objectMapper,
                                 ObjectProvider<EmgReplayBaseProvider> replayBaseProvider,
                                 @Value("${emg.log.export-task-type:" + DEFAULT_EXPORT_TASK_TYPE + "}")
                                 String exportTaskType) {
        this.roomLookup = roomLookup;
        this.accessGuard = accessGuard;
        this.eventService = eventService;
        this.eventMapper = eventMapper;
        this.seqService = seqService;
        this.taskSpiAdapter = taskSpiAdapter;
        this.objectMapper = objectMapper;
        this.replayBaseProvider = replayBaseProvider;
        this.exportTaskType = exportTaskType;
    }

    /**
     * 留痕分页（E801）。
     *
     * @param roomNo    房间号
     * @param operatorId 操作人筛选
     * @param opType    操作类型筛选
     * @param beginTime 起始时间
     * @param endTime   结束时间
     * @param pageNum   页码
     * @param pageSize  每页条数
     * @param userId    查看者
     * @return 分页结果
     */
    @Override
    public EmgPlotLogPageVo page(String roomNo, Long operatorId, String opType, OffsetDateTime beginTime,
                                 OffsetDateTime endTime, int pageNum, int pageSize, Long userId) {
        // pageNum 同时限制上限：offset = (pageNum-1)*pageSize 超出 int 后回绕成负数，
        // PostgreSQL 的 OFFSET 负数会直接报错并变成 500，而不是前端可处理的 6103。
        if (pageNum < 1 || pageNum > MAX_PAGE_NUM || pageSize < 1 || pageSize > MAX_LOG_PAGE_SIZE) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID,
                    "pageNum 必须在 1—" + MAX_PAGE_NUM + " 之间，pageSize 必须在 1—"
                            + MAX_LOG_PAGE_SIZE + " 之间");
        }
        String normalizedOpType = normalizeOpType(opType);
        validateTimeRange(beginTime, endTime);
        EmgRoom room = requireReadableRoom(roomNo, userId);
        int offset = (pageNum - 1) * pageSize;
        List<EmgPlotLog> rows = EmgDataSourceContext.runOnSlave(() -> eventMapper.selectLogPage(
                room.getRoomId(), operatorId, normalizedOpType, beginTime, endTime, offset, pageSize));
        long total = EmgDataSourceContext.runOnSlave(() -> eventMapper.countLogPage(
                room.getRoomId(), operatorId, normalizedOpType, beginTime, endTime));
        List<EmgPlotLogRowVo> vos = new ArrayList<>(rows.size());
        for (EmgPlotLog row : rows) {
            vos.add(new EmgPlotLogRowVo(row.getLogId(), row.getPlotId(), row.getSeqNo(), row.getOpType(),
                    row.getEventType(), row.getOperatorId(), row.getOperatorName(), row.getOpTime(),
                    row.getTraceId()));
        }
        return new EmgPlotLogPageVo(List.copyOf(vos), total, pageNum, pageSize);
    }

    /**
     * 时间轴（E802）。
     *
     * @param roomNo   房间号
     * @param afterSeq 起始序号
     * @param pageSize 单页条数
     * @param userId   查看者
     * @return 事件页
     */
    @Override
    public EmgRoomEventPageVo timeline(String roomNo, Long afterSeq, Integer pageSize, Long userId) {
        return eventService.pull(roomNo, afterSeq, pageSize, userId);
    }

    /**
     * 单条留痕详情（E803）。
     *
     * @param roomNo 房间号
     * @param logId  留痕主键
     * @param userId 查看者
     * @return 详情
     */
    @Override
    public EmgPlotLogDetailVo detail(String roomNo, Long logId, Long userId) {
        if (logId == null) {
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "logId 不能为空");
        }
        EmgRoom room = requireReadableRoom(roomNo, userId);
        EmgPlotLog row = EmgDataSourceContext.runOnSlave(
                () -> eventMapper.selectByLogId(room.getRoomId(), logId));
        if (row == null) {
            // 与图形不可见同口径：不区分「不存在」与「不属于该房间」
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "留痕记录不存在或不可见");
        }
        return new EmgPlotLogDetailVo(row.getLogId(), room.getRoomNo(), row.getPlotId(), row.getSeqNo(),
                row.getOpType(), row.getEventType(), row.getOperatorId(), row.getOperatorName(),
                row.getOpTime(), readJson(row.getBeforeSnapshot()), readJson(row.getAfterSnapshot()),
                row.getTraceId());
    }

    /**
     * 回放到指定序号（E804）。
     *
     * @param roomNo   房间号
     * @param afterSeq 起始序号
     * @param maxSeq   上界序号
     * @param pageSize 单页条数
     * @param userId   查看者
     * @return 事件页与底图
     */
    @Override
    public EmgPlotReplayVo replay(String roomNo, Long afterSeq, Long maxSeq, Integer pageSize, Long userId) {
        int size = pageSize == null ? DEFAULT_REPLAY_PAGE_SIZE : pageSize;
        if (size < 1 || size > MAX_REPLAY_PAGE_SIZE) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID,
                    "pageSize 必须在 1—" + MAX_REPLAY_PAGE_SIZE + " 之间");
        }
        long from = afterSeq == null ? 0L : afterSeq;
        if (from < 0) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID, "afterSeq 不得为负数");
        }
        EmgRoom room = requireReadableRoom(roomNo, userId);
        long currentMax = seqService.currentMaxSeq(room.getRoomId());
        long upper = maxSeq == null ? currentMax : maxSeq;
        if (upper < 0) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID, "maxSeq 不得为负数");
        }
        if (upper > currentMax || from > currentMax) {
            // 留痕序号越界：6030 而不是空页，避免前端把「超出范围」误当成「回放结束」
            throw new EmgBizException(EmgErrorCode.REPLAY_SEQ_OUT_OF_RANGE,
                    "回放序号超出范围：afterSeq=" + from + ", maxSeq=" + upper + ", currentMax=" + currentMax);
        }
        if (upper < from) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID, "maxSeq 不得小于 afterSeq");
        }
        List<EmgPlotLog> rows = EmgDataSourceContext.runOnSlave(
                () -> eventMapper.selectSeqRange(room.getRoomId(), from, upper, size + 1));
        boolean hasMore = rows.size() > size;
        if (hasMore) {
            rows = new ArrayList<>(rows.subList(0, size));
        }
        List<EmgWsEnvelope> events = new ArrayList<>(rows.size());
        long nextAfterSeq = from;
        for (EmgPlotLog row : rows) {
            events.add(EmgEventEnvelopeMapper.toEnvelope(room.getRoomNo(), row));
            nextAfterSeq = Math.max(nextAfterSeq, row.getSeqNo());
        }
        return new EmgPlotReplayVo(List.copyOf(events), nextAfterSeq, upper, hasMore, resolveBase(roomNo, from));
    }

    /**
     * 导出留痕（E805）。
     *
     * @param roomNo     房间号
     * @param operatorId 操作人筛选
     * @param opType     操作类型筛选
     * @param beginTime  起始时间
     * @param endTime    结束时间
     * @param userId     操作人
     * @return 任务号
     */
    @Override
    public EmgPlotExportVo export(String roomNo, Long operatorId, String opType, OffsetDateTime beginTime,
                                  OffsetDateTime endTime, Long userId) {
        String normalizedOpType = normalizeOpType(opType);
        validateTimeRange(beginTime, endTime);
        EmgRoom room = requireReadableRoom(roomNo, userId);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("roomNo", roomNo);
        params.put("roomId", room.getRoomId());
        params.put("operatorId", operatorId);
        params.put("opType", normalizedOpType);
        params.put("beginTime", beginTime == null ? null : beginTime.toString());
        params.put("endTime", endTime == null ? null : endTime.toString());
        params.put("format", "CSV");
        Long taskId = taskSpiAdapter.submit(new TaskSubmitCmd(exportTaskType,
                roomNo + ":" + userId + ":" + System.currentTimeMillis(), params));
        if (taskId == null) {
            throw new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE, "导出任务提交失败");
        }
        log.info("留痕导出任务已提交：roomNo={}, taskId={}", roomNo, taskId);
        return new EmgPlotExportVo(String.valueOf(taskId));
    }

    /**
     * 留痕统计（E806）。
     *
     * @param roomNo    房间号
     * @param beginTime 起始时间
     * @param endTime   结束时间
     * @param userId    查看者
     * @return 统计结果
     */
    @Override
    public EmgPlotLogStatVo stat(String roomNo, OffsetDateTime beginTime, OffsetDateTime endTime, Long userId) {
        validateTimeRange(beginTime, endTime);
        EmgRoom room = requireReadableRoom(roomNo, userId);
        Map<String, Object> stat = EmgDataSourceContext.runOnSlave(
                () -> eventMapper.selectLogStat(room.getRoomId(), beginTime, endTime));
        List<Map<String, Object>> byType = EmgDataSourceContext.runOnSlave(
                () -> eventMapper.selectStatByOpType(room.getRoomId(), beginTime, endTime));
        List<Map<String, Object>> byOperator = EmgDataSourceContext.runOnSlave(
                () -> eventMapper.selectStatByOperator(room.getRoomId(), beginTime, endTime));
        List<EmgPlotLogStatItemVo> opTypeItems = new ArrayList<>(byType.size());
        for (Map<String, Object> row : byType) {
            String key = String.valueOf(row.get("opType"));
            opTypeItems.add(new EmgPlotLogStatItemVo(key, opTypeLabel(key), toLong(row.get("cnt"))));
        }
        List<EmgPlotLogStatItemVo> operatorItems = new ArrayList<>(byOperator.size());
        for (Map<String, Object> row : byOperator) {
            String key = String.valueOf(row.get("operatorId"));
            Object name = row.get("operatorName");
            operatorItems.add(new EmgPlotLogStatItemVo(key, name == null ? null : String.valueOf(name),
                    toLong(row.get("cnt"))));
        }
        return new EmgPlotLogStatVo(toLong(stat == null ? null : stat.get("total")),
                toLong(stat == null ? null : stat.get("minSeq")),
                toLong(stat == null ? null : stat.get("maxSeq")),
                List.copyOf(opTypeItems), List.copyOf(operatorItems));
    }

    /**
     * 要求房间可读并返回房间。
     *
     * @param roomNo 房间号
     * @param userId 当前用户
     * @return 房间
     */
    private EmgRoom requireReadableRoom(String roomNo, Long userId) {
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireReadable(room, me);
        return room;
    }

    /**
     * 解析回放底图。
     *
     * @param roomNo 房间号
     * @param fromSeq 起点序号
     * @return 底图对象，永不为 null
     */
    private Map<String, Object> resolveBase(String roomNo, long fromSeq) {
        EmgReplayBaseProvider provider = replayBaseProvider == null
                ? null : replayBaseProvider.getIfAvailable();
        if (provider == null) {
            return EMPTY_BASE;
        }
        try {
            Map<String, Object> base = provider.base(roomNo, fromSeq);
            return base == null ? EMPTY_BASE : base;
        } catch (RuntimeException e) {
            // 底图失败不能阻断回放：退化为空图后前端仍可逐条叠加留痕（§8.5 步骤 3 的降级）
            log.warn("回放底图获取失败，退化为空图：roomNo={}, cause={}", roomNo, e.getMessage());
            return EMPTY_BASE;
        }
    }

    /**
     * 校验操作类型取值。
     *
     * @param opType 入参
     * @return 归一后的操作类型名；入参为空返回 null
     */
    private String normalizeOpType(String opType) {
        if (opType == null || opType.isBlank()) {
            return null;
        }
        String normalized = opType.trim().toUpperCase(java.util.Locale.ROOT);
        for (EmgPlotOpType value : EmgPlotOpType.values()) {
            if (value.name().equals(normalized)) {
                return normalized;
            }
        }
        throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID, "opType 取值非法：" + opType);
    }

    /**
     * 校验时间范围。
     *
     * @param begin 起始
     * @param end   结束
     */
    private void validateTimeRange(OffsetDateTime begin, OffsetDateTime end) {
        if (begin != null && end != null && begin.isAfter(end)) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_TIME_RANGE_INVALID, "起始时间不得晚于结束时间");
        }
    }

    /**
     * 操作类型中文名。
     *
     * @param opType 操作类型
     * @return 中文名；未知返回原值
     */
    private String opTypeLabel(String opType) {
        if (opType == null) {
            return null;
        }
        return switch (opType) {
            case "CREATE" -> "新增";
            case "UPDATE" -> "修改";
            case "DELETE" -> "删除";
            case "MOVE" -> "移动";
            case "HIDE" -> "隐藏";
            case "SHOW" -> "显示";
            case "LOCK" -> "锁定";
            case "UNLOCK" -> "解锁";
            case "ZINDEX" -> "层级";
            case "PERM" -> "授权";
            case "ACTION" -> "动作";
            default -> opType;
        };
    }

    /**
     * 数字转换（PG 的 count 返回 Long，coalesce(min) 可能是 BigDecimal）。
     *
     * @param value 原值
     * @return 长整数；null 返回 0
     */
    private long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text) {
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException e) {
                return 0L;
            }
        }
        return 0L;
    }

    /**
     * JSON 文本转节点。
     *
     * @param json JSON 文本
     * @return 节点；空返回 NullNode
     */
    private JsonNode readJson(String json) {
        if (json == null || json.isBlank()) {
            return NullNode.getInstance();
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            log.warn("留痕快照解析失败，按空值返回：{}", e.getMessage());
            return NullNode.getInstance();
        }
    }
}
