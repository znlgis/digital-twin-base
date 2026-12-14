package com.ruoyi.emg.library;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgDataSourceContext;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.domain.dto.EmgActionBindDto;
import com.ruoyi.emg.domain.dto.EmgActionUpsertDto;
import com.ruoyi.emg.domain.dto.EmgEventAppendCmd;
import com.ruoyi.emg.domain.entity.EmgActionLib;
import com.ruoyi.emg.domain.entity.EmgPlot;
import com.ruoyi.emg.domain.entity.EmgPlotAction;
import com.ruoyi.emg.domain.entity.EmgPlotPerm;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgActionType;
import com.ruoyi.emg.domain.enums.EmgMemberPerm;
import com.ruoyi.emg.domain.enums.EmgPlotOpType;
import com.ruoyi.emg.domain.enums.EmgWsMessageType;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgActionBindVo;
import com.ruoyi.emg.domain.vo.EmgActionBindVo.EmgActionBindItem;
import com.ruoyi.emg.domain.vo.EmgActionDeleteVo;
import com.ruoyi.emg.domain.vo.EmgActionPageVo;
import com.ruoyi.emg.domain.vo.EmgActionUnbindVo;
import com.ruoyi.emg.domain.vo.EmgActionVo;
import com.ruoyi.emg.log.EmgRoomEventService;
import com.ruoyi.emg.mapper.EmgActionLibMapper;
import com.ruoyi.emg.mapper.EmgPlotActionMapper;
import com.ruoyi.emg.mapper.EmgPlotMapper;
import com.ruoyi.emg.mapper.EmgPlotPermMapper;
import com.ruoyi.emg.plot.EmgPlotPermEvaluator;
import com.ruoyi.emg.security.EmgRoomAccessGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 动作库与图形动作绑定实现（E401—E406）。
 *
 * <p>依据：详设 §6.6 表 6-11、业务方案 §5.9 表 5-14/5-15。</p>
 *
 * <h3>删除为什么分两种语义</h3>
 * <p>详设表 6-11 给 E404 的错误码是 6118（动作被引用不可删除）与 6019（绑定已存在）。
 * 动作是「效果语言」的字典，一旦被绑定引用过，物理删除会让已完成方案里的
 * {@code emg_plot_action.action_id} 指向不存在的动作，回放时那段动效无法解释。
 * 因此删除请求遇到「内置」或「已被引用」时返回 6118，并由调用方改用
 * {@code E403 更新 status=OFF} 完成<b>下线</b>——下线是显式的业务动作，
 * 需要在列表里可见（业务方案 §5.9「停用动作不会解除既有绑定的运行」）。</p>
 *
 * <h3>绑定上限与类型去重</h3>
 * <p>同一图形最多 3 个生效动作，且动作类型不重复（表 6-11 正文）。两项校验都在
 * <b>追加前</b>用一次连表查询确认，而不是插入后再查：插入后校验需要回滚，
 * 而 PostgreSQL 的唯一约束冲突会中止整个事务，捕获后无法继续执行其它语句。
 * 数量超限用 6018（取值越界或批量数量超限），重复绑定用 6019。</p>
 *
 * <h3>为什么循环次数 0 放行</h3>
 * <p>表 5-15 写「循环次数 1 至 99 或 0 表示无限，0 仅大屏允许」。服务端无法可靠判断
 * 当前终端是否大屏（同一令牌可在管理端与门户使用），拒绝 0 会让大屏永远配不出无限循环；
 * 放行 0 后由播放端按场景降级为静态高亮（表 5-14「同时播放动画不超过 200 个」的降级口径），
 * 这是唯一不牺牲能力的取舍。</p>
 *
 * <h3>解绑为什么是逻辑停用</h3>
 * <p>绑定随版本快照归档、随方案还原（表 5-9「动作绑定按 bind_id 重建」）。
 * 物理删除会让已归档快照里的 bind_id 失去反查对象，恢复版本时那条动效会静默消失。
 * 因此 {@code status=OFF} 保留行，回放与快照仍能解析。</p>
 *
 * @author 项目实施组
 */
@Service
public class EmgActionServiceImpl implements EmgActionService {

    private static final Logger log = LoggerFactory.getLogger(EmgActionServiceImpl.class);

    /** 分页硬上限（§6.1 分页约定） */
    private static final int MAX_PAGE_SIZE = 200;

    /** 单图形生效动作上限（表 6-11 正文） */
    private static final int MAX_ACTIONS_PER_PLOT = 3;

    /** 动作名称长度区间 */
    private static final int MIN_NAME_LENGTH = 2;
    private static final int MAX_NAME_LENGTH = 64;

    private final EmgActionLibMapper actionMapper;
    private final EmgPlotActionMapper bindingMapper;
    private final EmgPlotMapper plotMapper;
    private final EmgPlotPermMapper permMapper;
    private final EmgRoomLookup roomLookup;
    private final EmgRoomAccessGuard accessGuard;
    private final EmgRoomEventService eventService;
    private final EmgPlotPermEvaluator permEvaluator;
    private final EmgActionParamsValidator paramsValidator;
    private final ObjectMapper objectMapper;

    /**
     * 构造动作服务。
     *
     * @param actionMapper     动作库 Mapper
     * @param bindingMapper    绑定 Mapper
     * @param plotMapper       图形 Mapper
     * @param permMapper       图形授权 Mapper
     * @param roomLookup       房间读取原语
     * @param accessGuard      准入守卫
     * @param eventService     事件写入入口（取号 + 留痕 + 广播）
     * @param permEvaluator    图形级权限判定
     * @param paramsValidator  参数取值域校验
     * @param objectMapper     JSON 序列化器
     */
    public EmgActionServiceImpl(EmgActionLibMapper actionMapper, EmgPlotActionMapper bindingMapper,
                                EmgPlotMapper plotMapper, EmgPlotPermMapper permMapper,
                                EmgRoomLookup roomLookup, EmgRoomAccessGuard accessGuard,
                                EmgRoomEventService eventService, EmgPlotPermEvaluator permEvaluator,
                                EmgActionParamsValidator paramsValidator, ObjectMapper objectMapper) {
        this.actionMapper = actionMapper;
        this.bindingMapper = bindingMapper;
        this.plotMapper = plotMapper;
        this.permMapper = permMapper;
        this.roomLookup = roomLookup;
        this.accessGuard = accessGuard;
        this.eventService = eventService;
        this.permEvaluator = permEvaluator;
        this.paramsValidator = paramsValidator;
        this.objectMapper = objectMapper;
    }

    /**
     * 动作库分页（E401）。
     *
     * @param actionType 类型筛选，可空
     * @param keyword    关键字，可空
     * @param status     状态筛选，可空
     * @param pageNum    页码
     * @param pageSize   每页条数
     * @return 分页结果
     */
    @Override
    public EmgActionPageVo page(String actionType, String keyword, String status, Integer pageNum,
                                Integer pageSize) {
        int size = normalizePageSize(pageSize);
        int num = normalizePageNum(pageNum);
        String type = normalizeTypeFilter(actionType);
        String normalizedStatus = normalizeStatusFilter(status);
        long total = EmgDataSourceContext.runOnSlave(
                () -> actionMapper.countPage(type, blankToNull(keyword), normalizedStatus));
        List<EmgActionLib> rows = EmgDataSourceContext.runOnSlave(() -> actionMapper.selectPage(
                type, blankToNull(keyword), normalizedStatus, (num - 1) * size, size));
        List<EmgActionVo> vos = new ArrayList<>(rows.size());
        for (EmgActionLib row : rows) {
            vos.add(toVo(row));
        }
        return new EmgActionPageVo(List.copyOf(vos), total, num, size);
    }

    /**
     * 新增动作（E402）。
     *
     * @param dto    入参
     * @param userId 操作人
     * @return 动作视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgActionVo create(EmgActionUpsertDto dto, Long userId) {
        if (dto == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "入参不能为空");
        }
        String name = requireName(dto.actionName());
        EmgActionType type = requireType(dto.type());
        Map<String, Object> params = paramsValidator.merge(null, dto.params());
        paramsValidator.validate(type, params);
        String status = normalizeStatusOrDefault(dto.status(), "ON");
        EmgActionLib action = new EmgActionLib();
        action.setActionName(name);
        action.setActionType(type.name());
        action.setParamsDefault(toJson(params));
        action.setCategory(blankToNull(dto.category()));
        action.setBuiltin(Boolean.FALSE);
        action.setOwnerId(userId);
        action.setStatus(status);
        EmgDataSourceContext.runOnSlave(() -> actionMapper.insert(action));
        log.info("动作已创建：actionId={}, type={}, userId={}", action.getActionId(), type, userId);
        return toVo(EmgDataSourceContext.runOnSlave(() -> actionMapper.selectById(action.getActionId())));
    }

    /**
     * 修改动作（E403）。
     *
     * <p>已被引用的动作<b>不允许改类型</b>：绑定表只存 action_id，改类型会让
     * 「同图形同类型唯一」的既有绑定瞬间违反约束（例如把一个 BLINK 动作改成 ROTATE，
     * 图形上就同时出现了两个 ROTATE）。改名称、参数、分类是安全的，不受此限制。</p>
     *
     * @param actionId 动作 ID
     * @param dto      入参
     * @param userId   操作人
     * @return 动作视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgActionVo update(Long actionId, EmgActionUpsertDto dto, Long userId) {
        EmgActionLib current = requireAction(actionId);
        if (dto == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "入参不能为空");
        }
        EmgActionLib update = new EmgActionLib();
        update.setActionId(actionId);
        if (dto.actionName() != null) {
            update.setActionName(requireName(dto.actionName()));
        }
        if (dto.type() != null) {
            EmgActionType next = requireType(dto.type());
            if (!next.name().equals(current.getActionType())) {
                long bound = EmgDataSourceContext.runOnSlave(() -> actionMapper.countBound(actionId));
                if (bound > 0) {
                    throw new EmgBizException(EmgErrorCode.ACTION_REFERENCED,
                            "动作已被 " + bound + " 个绑定引用，不允许修改类型");
                }
                update.setActionType(next.name());
            }
        }
        if (dto.params() != null) {
            EmgActionType type = EmgActionType.fromCode(update.getActionType() == null
                    ? current.getActionType() : update.getActionType())
                    .orElseThrow(() -> new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE, "动作类型非法"));
            EmgActionType effective = EmgActionType.fromCode(current.getActionType()).orElse(type);
            Map<String, Object> merged = paramsValidator.merge(parseParams(current.getParamsDefault()), dto.params());
            paramsValidator.validate(effective, merged);
            update.setParamsDefault(toJson(merged));
        }
        if (dto.category() != null) {
            update.setCategory(blankToNull(dto.category()));
        }
        if (dto.status() != null) {
            update.setStatus(normalizeStatusOrDefault(dto.status(), current.getStatus()));
        }
        EmgDataSourceContext.runOnSlave(() -> actionMapper.updateSelective(update));
        log.info("动作已修改：actionId={}, userId={}", actionId, userId);
        return toVo(EmgDataSourceContext.runOnSlave(() -> actionMapper.selectById(actionId)));
    }

    /**
     * 删除动作（E404）。
     *
     * @param actionId 动作 ID
     * @param userId   操作人
     * @return 删除结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgActionDeleteVo remove(Long actionId, Long userId) {
        EmgActionLib action = requireAction(actionId);
        if (Boolean.TRUE.equals(action.getBuiltin())) {
            throw new EmgBizException(EmgErrorCode.ACTION_REFERENCED, "内置动作不可删除，请改为停用");
        }
        long bound = EmgDataSourceContext.runOnSlave(() -> actionMapper.countBound(actionId));
        if (bound > 0) {
            throw new EmgBizException(EmgErrorCode.ACTION_REFERENCED,
                    "动作已被 " + bound + " 个绑定引用，只能停用（status=OFF）");
        }
        EmgDataSourceContext.runOnSlave(() -> actionMapper.deleteById(actionId));
        log.info("动作已物理删除：actionId={}, userId={}", actionId, userId);
        return new EmgActionDeleteVo(actionId, true, null);
    }

    /**
     * 绑定动作到图形（E405）。
     *
     * @param roomNo       房间号
     * @param plotId       图形 UUID
     * @param dto          入参
     * @param userId       操作人
     * @param operatorName 操作人姓名
     * @return 绑定结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgActionBindVo bind(String roomNo, UUID plotId, EmgActionBindDto dto, Long userId,
                                String operatorName) {
        if (dto == null || dto.actionId() == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "actionId 不能为空");
        }
        EmgRoom room = requireWritableRoom(roomNo, userId, EmgMemberPerm.PLOT);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        EmgPlot plot = requireEditablePlot(room, me, plotId, userId);
        EmgActionLib action = requireAction(dto.actionId());
        if (!"ON".equals(action.getStatus())) {
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE,
                    "动作已停用：" + action.getActionName());
        }
        EmgActionType type = EmgActionType.fromCode(action.getActionType())
                .orElseThrow(() -> new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE, "动作类型非法"));
        Map<String, Object> effective = paramsValidator.merge(parseParams(action.getParamsDefault()), dto.params());
        paramsValidator.validate(type, effective);
        int duration = paramsValidator.validateDuration(type, dto.durationMs());
        int loop = paramsValidator.validateLoopCount(dto.loopCount());

        // 同一动作可能已有历史绑定行（解绑只是 status=OFF）；(plot_id, action_id) 是物理唯一约束，
        // 直接 INSERT 会撞约束并中止事务，因此先按动作查一次，命中则走 UPDATE 复活。
        EmgPlotAction sameAction = EmgDataSourceContext.runOnSlave(
                () -> bindingMapper.selectByPlotAndAction(plotId, dto.actionId()));
        EmgPlotAction existing = EmgDataSourceContext.runOnSlave(
                () -> bindingMapper.selectActiveByPlotAndType(plotId, type.name()));
        boolean override = Boolean.TRUE.equals(dto.override());
        boolean sameActionActive = sameAction != null && "ON".equals(sameAction.getStatus());
        long bindId;
        if (sameActionActive) {
            // 已生效的同一动作：不声明覆盖时按 6019 提示（详设表 6-11 E405 的错误码），
            // 声明覆盖则覆盖参数与时长。
            if (!override) {
                throw new EmgBizException(EmgErrorCode.ACTION_BIND_EXISTS, "动作已绑定，是否覆盖");
            }
            EmgPlotAction update = new EmgPlotAction();
            update.setBindId(sameAction.getBindId());
            update.setParams(toJson(effective));
            update.setDurationMs(duration);
            update.setLoopCount(loop);
            update.setStatus("ON");
            EmgDataSourceContext.runOnSlave(() -> bindingMapper.updateByBindId(update));
            bindId = sameAction.getBindId();
        } else if (sameAction != null) {
            // 存在历史绑定行但已停用：解绑后重新绑定。必须走 UPDATE 复活，
            // 因为 (plot_id, action_id) 是物理唯一约束，INSERT 会撞约束并中止事务。
            EmgPlotAction update = new EmgPlotAction();
            update.setBindId(sameAction.getBindId());
            update.setParams(toJson(effective));
            update.setDurationMs(duration);
            update.setLoopCount(loop);
            update.setStatus("ON");
            EmgDataSourceContext.runOnSlave(() -> bindingMapper.updateByBindId(update));
            bindId = sameAction.getBindId();
        } else if (existing != null && !existing.getActionId().equals(dto.actionId())) {
            // 同类型已被另一个动作占用：类型不重复是硬约束，覆盖也会产生两个同类型动作，
            // 因此不提供「覆盖成另一个动作」的分支，只给出明确提示。
            throw new EmgBizException(EmgErrorCode.ACTION_BIND_EXISTS,
                    "该图形已绑定 " + type + " 类型动作，请先解绑再绑定新动作");
        } else {
            long active = EmgDataSourceContext.runOnSlave(() -> bindingMapper.countActiveByPlot(plotId));
            if (active >= MAX_ACTIONS_PER_PLOT) {
                throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE,
                        "同一图形最多绑定 " + MAX_ACTIONS_PER_PLOT + " 个动作");
            }
            EmgPlotAction binding = new EmgPlotAction();
            binding.setPlotId(plotId);
            binding.setActionId(dto.actionId());
            binding.setParams(toJson(effective));
            binding.setDurationMs(duration);
            binding.setLoopCount(loop);
            binding.setStatus("ON");
            EmgDataSourceContext.runOnSlave(() -> bindingMapper.insert(binding));
            bindId = binding.getBindId();
        }
        List<EmgActionBindItem> bindings = EmgDataSourceContext.runOnSlave(
                () -> toBindItems(bindingMapper.selectActiveByPlot(plotId)));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("plotId", plotId.toString());
        payload.put("bindings", bindings);
        EmgEventAppendCmd cmd = new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), plotId,
                EmgPlotOpType.ACTION, userId, operatorName, null, toJson(effective),
                EmgWsMessageType.PLOT_ACTION, payload);
        long seq = eventService.append(cmd);
        log.info("动作已绑定：roomNo={}, plotId={}, bindId={}, actionId={}, seq={}",
                roomNo, plotId, bindId, dto.actionId(), seq);
        return new EmgActionBindVo(bindId, plotId, dto.actionId(), type.name(), duration, loop,
                effective, bindings, seq);
    }

    /**
     * 解绑动作（E406）。
     *
     * @param roomNo       房间号
     * @param plotId       图形 UUID
     * @param bindId       绑定 ID
     * @param userId       操作人
     * @param operatorName 操作人姓名
     * @return 解绑结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgActionUnbindVo unbind(String roomNo, UUID plotId, Long bindId, Long userId,
                                    String operatorName) {
        if (bindId == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "bindId 不能为空");
        }
        EmgRoom room = requireWritableRoom(roomNo, userId, EmgMemberPerm.PLOT);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        requireEditablePlot(room, me, plotId, userId);
        EmgPlotAction binding = EmgDataSourceContext.runOnSlave(() -> bindingMapper.selectByBindId(bindId));
        if (binding == null || !plotId.equals(binding.getPlotId())) {
            throw new EmgBizException(EmgErrorCode.GRANT_NOT_FOUND, "绑定记录不存在或不属于该图形");
        }
        EmgDataSourceContext.runOnSlave(() -> bindingMapper.deactivate(bindId));
        List<EmgActionBindItem> bindings = EmgDataSourceContext.runOnSlave(
                () -> toBindItems(bindingMapper.selectActiveByPlot(plotId)));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("plotId", plotId.toString());
        payload.put("bindings", bindings);
        long seq = eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), plotId,
                EmgPlotOpType.ACTION, userId, operatorName, null, null,
                EmgWsMessageType.PLOT_ACTION, payload));
        log.info("动作已解绑：roomNo={}, plotId={}, bindId={}, seq={}", roomNo, plotId, bindId, seq);
        return new EmgActionUnbindVo(bindId, plotId, seq);
    }

    /**
     * 读取必需的动作记录。
     *
     * @param actionId 动作 ID
     * @return 动作
     */
    private EmgActionLib requireAction(Long actionId) {
        if (actionId == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "actionId 不能为空");
        }
        EmgActionLib action = EmgDataSourceContext.runOnSlave(() -> actionMapper.selectById(actionId));
        if (action == null) {
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "动作不存在：" + actionId);
        }
        return action;
    }

    /**
     * 要求房间可写并具备指定席位权限。
     *
     * @param roomNo   房间号
     * @param userId   当前用户
     * @param required 所需权限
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
     * 读取图形并要求当前用户可编辑（含锁定判定）。
     *
     * @param room   房间
     * @param member 当前成员
     * @param plotId 图形 UUID
     * @param userId 当前用户
     * @return 图形
     */
    private EmgPlot requireEditablePlot(EmgRoom room, EmgRoomMember member, UUID plotId, Long userId) {
        if (plotId == null) {
            throw new EmgBizException(EmgErrorCode.PLOT_NOT_FOUND);
        }
        EmgPlot plot = EmgDataSourceContext.runOnSlave(
                () -> plotMapper.selectByRoomAndPlot(room.getRoomId(), plotId));
        if (plot == null) {
            throw new EmgBizException(EmgErrorCode.PLOT_NOT_FOUND);
        }
        List<EmgPlotPerm> grants = EmgDataSourceContext.runOnSlave(() -> permMapper.selectByPlotId(plotId));
        boolean owner = accessGuard.isOwner(room, userId);
        if (!owner && !permEvaluator.canEdit(plot, userId, member == null ? null : member.getDeptId(), grants)) {
            throw new EmgBizException(EmgErrorCode.PLOT_EDIT_DENIED);
        }
        if (Boolean.TRUE.equals(plot.getLocked()) && !permEvaluator.canBypassLock(plot, room.getOwnerId(), userId,
                member == null ? null : member.getDeptId(), grants)) {
            throw new EmgBizException(EmgErrorCode.PLOT_LOCKED,
                    "图形已锁定，绑定动作前请先解锁");
        }
        return plot;
    }

    /**
     * 绑定实体转摘要。
     *
     * @param rows 绑定列表
     * @return 摘要列表
     */
    private List<EmgActionBindItem> toBindItems(List<EmgPlotAction> rows) {
        List<EmgActionBindItem> items = new ArrayList<>(rows.size());
        for (EmgPlotAction row : rows) {
            items.add(new EmgActionBindItem(row.getBindId(), row.getActionId(), row.getActionName(),
                    row.getActionType(), row.getDurationMs(), row.getLoopCount(), parseParams(row.getParams())));
        }
        return List.copyOf(items);
    }

    /**
     * 动作实体转视图。
     *
     * @param action 动作实体
     * @return 视图
     */
    private EmgActionVo toVo(EmgActionLib action) {
        if (action == null) {
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "动作不存在");
        }
        return new EmgActionVo(action.getActionId(), action.getActionName(), action.getActionType(),
                parseParams(action.getParamsDefault()), action.getCategory(), action.getBuiltin(),
                action.getStatus(), action.getCreateTime());
    }

    /**
     * 校验动作名称。
     *
     * @param name 名称
     * @return 去空白后的名称
     */
    private String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "动作名称不能为空");
        }
        String trimmed = name.trim();
        if (trimmed.length() < MIN_NAME_LENGTH || trimmed.length() > MAX_NAME_LENGTH) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FIELD_OUT_OF_RANGE,
                    "动作名称应为 " + MIN_NAME_LENGTH + "—" + MAX_NAME_LENGTH + " 字");
        }
        return trimmed;
    }

    /**
     * 校验动作类型。
     *
     * @param code 类型编码
     * @return 类型
     */
    private EmgActionType requireType(String code) {
        return EmgActionType.fromCode(code)
                .orElseThrow(() -> new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE,
                        "动作类型必须是 BLINK/SCALE/ROTATE/PATH 之一"));
    }

    /**
     * 归一类型筛选参数。
     *
     * @param actionType 入参
     * @return 类型名；空返回 null
     */
    private String normalizeTypeFilter(String actionType) {
        if (actionType == null || actionType.isBlank()) {
            return null;
        }
        return requireType(actionType).name();
    }

    /**
     * 归一状态筛选参数。
     *
     * @param status 入参
     * @return ON/OFF；空返回 null
     */
    private String normalizeStatusFilter(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        if (!"ON".equals(normalized) && !"OFF".equals(normalized)) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "状态只能是 ON 或 OFF");
        }
        return normalized;
    }

    /**
     * 归一状态或取默认。
     *
     * @param status       入参
     * @param defaultValue 默认值
     * @return 状态
     */
    private String normalizeStatusOrDefault(String status, String defaultValue) {
        String filter = normalizeStatusFilter(status);
        return filter == null ? defaultValue : filter;
    }

    /**
     * 归一页码。
     *
     * @param pageNum 入参
     * @return 合法页码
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
     * @return 合法条数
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

    /**
     * 解析 JSON 参数。
     *
     * @param json JSON 文本
     * @return 参数 Map；空或解析失败返回空 Map
     */
    private Map<String, Object> parseParams(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() { });
        } catch (Exception e) {
            // 库里存在的手工数据可能不合法；动作面板降级为空参数而不是让整个列表 500
            log.warn("动作参数解析失败，按空参数返回：{}", e.getMessage());
            return new LinkedHashMap<>();
        }
    }

    /**
     * 序列化 JSON。
     *
     * @param value 值
     * @return JSON 文本
     */
    private String toJson(Object value) {
        try {
            return value == null ? null : objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE, "动作参数序列化失败", e);
        }
    }
}
