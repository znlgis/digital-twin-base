package com.ruoyi.emg.library;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgDataSourceContext;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.domain.dto.EmgCardTemplateUpsertDto;
import com.ruoyi.emg.domain.dto.EmgEventAppendCmd;
import com.ruoyi.emg.domain.dto.EmgRoomTemplateUpsertDto;
import com.ruoyi.emg.domain.dto.EmgTemplateApplyDto;
import com.ruoyi.emg.domain.dto.EmgTextTemplateUpsertDto;
import com.ruoyi.emg.domain.entity.EmgCardTemplate;
import com.ruoyi.emg.domain.entity.EmgIcon;
import com.ruoyi.emg.domain.entity.EmgIconCatalog;
import com.ruoyi.emg.domain.entity.EmgPlot;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.entity.EmgRoomTemplate;
import com.ruoyi.emg.domain.entity.EmgTextTemplate;
import com.ruoyi.emg.domain.enums.EmgCardFieldSource;
import com.ruoyi.emg.domain.enums.EmgMemberPerm;
import com.ruoyi.emg.domain.enums.EmgPlotOpType;
import com.ruoyi.emg.domain.enums.EmgPlotType;
import com.ruoyi.emg.domain.enums.EmgTextType;
import com.ruoyi.emg.domain.enums.EmgWsMessageType;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgCardTemplatePageVo;
import com.ruoyi.emg.domain.vo.EmgCardTemplateVo;
import com.ruoyi.emg.domain.vo.EmgIconCatalogNodeVo;
import com.ruoyi.emg.domain.vo.EmgRoomTemplatePageVo;
import com.ruoyi.emg.domain.vo.EmgRoomTemplateVo;
import com.ruoyi.emg.domain.vo.EmgTemplateApplyVo;
import com.ruoyi.emg.domain.vo.EmgTemplatePreviewVo;
import com.ruoyi.emg.domain.vo.EmgTextTemplatePageVo;
import com.ruoyi.emg.domain.vo.EmgTextTemplateVo;
import com.ruoyi.emg.log.EmgRoomEventService;
import com.ruoyi.emg.mapper.EmgCardTemplateMapper;
import com.ruoyi.emg.mapper.EmgIconCatalogMapper;
import com.ruoyi.emg.mapper.EmgIconMapper;
import com.ruoyi.emg.mapper.EmgPlotMapper;
import com.ruoyi.emg.mapper.EmgRoomMapper;
import com.ruoyi.emg.mapper.EmgRoomTemplateMapper;
import com.ruoyi.emg.mapper.EmgTextTemplateMapper;
import com.ruoyi.emg.plot.EmgPlotGeoJsonValidator;
import com.ruoyi.emg.security.EmgRoomAccessGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 模板服务实现（E601—E610）。
 *
 * <p>依据：详设 §6.7 表 6-13、业务方案 §5.7 表 5-11、§5.10 表 5-16/5-17。</p>
 *
 * <h3>模板应用为什么能幂等</h3>
 * <p>详设 §6.7 正文要求「同一房间重复应用同一模板，已存在的同名图元与图层结构不重复创建，
 * 返回结果中标注跳过数量」。实现取「确定性主键」而不是「先查名字再插入」：</p>
 * <ol>
 *   <li>plotId 由 {@code (roomId, templateId, layerKey, plotKey)} 经
 *       {@link UUID#nameUUIDFromBytes} 派生，同一输入恒定得到同一 UUID；</li>
 *   <li>应用前一次性查出这批 UUID 里已存在的，已存在的计入 skippedCount，其余插入；</li>
 *   <li>并发重复应用时后到的那次会撞主键，由数据库唯一约束兜住，不会产生重复图元。</li>
 * </ol>
 * <p>按名字判重做不到这一点：用户可以重命名图元，重命名后再应用就会重复创建；
 * 且 emg_plot 没有 (room_id, name) 唯一约束，判重只能靠一次全表扫描。</p>
 *
 * <h3>为什么应用只写一条汇总留痕</h3>
 * <p>详设 §6.7 正文「应用动作会写一条留痕，操作类型记为 UPDATE，便于回溯模板版本切换」。
 * 一次应用可能落几十个图元，逐条留痕会产生广播风暴；这里写<b>一条汇总留痕</b>并带
 * templateId 与 appliedCount，逐图元明细由图形自身的 CREATE 留痕回答。</p>
 *
 * <h3>系统模板为什么不能删</h3>
 * <p>业务方案 §5.7「系统预置不可删除仅可停用」。删除接口对 SYSTEM 作用域返回 6008；
 * 即使不是系统模板，被房间引用时也拒绝（6119），避免已建房房间的 template_id 悬空。</p>
 *
 * <p><b>通过接口创建的模板一律是 PERSONAL</b>：接口没有「设为系统模板」的入口，
 * 系统预置模板由迁移脚本随版本发布。这样普通用户既不能把自己建的模板伪装成系统模板，
 * 也不会因为误删系统模板而让所有房间失去初始配置。</p>
 *
 * @author 项目实施组
 */
@Service
public class EmgTemplateServiceImpl implements EmgTemplateService {

    private static final Logger log = LoggerFactory.getLogger(EmgTemplateServiceImpl.class);

    /** 分页硬上限（§6.1） */
    private static final int MAX_PAGE_SIZE = 200;

    /** 文本模板字号区间（表 5-16） */
    private static final int MIN_FONT_SIZE = 8;
    private static final int MAX_FONT_SIZE = 72;

    /** 卡片字段数量（§4.4 表 4-5「最多 12 个」） */
    private static final int MIN_CARD_FIELDS = 1;
    private static final int MAX_CARD_FIELDS = 12;

    /** 卡片显示名长度：§4.4 表 4-5「不超过 20 字」，表 5-17「2 至 12 字」取并集 */
    private static final int MIN_CARD_LABEL = 2;
    private static final int MAX_CARD_LABEL = 20;

    /** 受限字体集合（表 5-16） */
    private static final List<String> ALLOWED_FONTS = List.of(
            "思源黑体", "思源宋体", "微软雅黑", "宋体", "黑体", "Arial", "Times New Roman");

    /** 十六进制颜色 */
    private static final Pattern COLOR_PATTERN = Pattern.compile("^#[0-9a-fA-F]{6}$");

    /** 站内相对路径与 https 绝对地址（与 EmgCardTemplateResolver 同一口径） */
    private static final Pattern INTERNAL_PATH = Pattern.compile("^/(?!/).*");
    private static final Pattern HTTPS_URL = Pattern.compile("^https://[^\\s]+$");

    /** 跳转模板占位符 */
    private static final Pattern PLACEHOLDER_REF = Pattern.compile("\\{[A-Za-z0-9_\\-]+}");

    private final EmgRoomTemplateMapper roomTemplateMapper;
    private final EmgTextTemplateMapper textTemplateMapper;
    private final EmgCardTemplateMapper cardTemplateMapper;
    private final EmgIconCatalogMapper catalogMapper;
    private final EmgIconMapper iconMapper;
    private final EmgPlotMapper plotMapper;
    private final EmgRoomMapper roomMapper;
    private final EmgRoomLookup roomLookup;
    private final EmgRoomAccessGuard accessGuard;
    private final EmgRoomEventService eventService;
    private final EmgPlotGeoJsonValidator geoValidator;
    private final ObjectMapper objectMapper;
    private final int maxPlotsPerRoom;

    /**
     * 构造模板服务。
     *
     * @param roomTemplateMapper 事件模板 Mapper
     * @param textTemplateMapper 文本模板 Mapper
     * @param cardTemplateMapper 卡片模板 Mapper
     * @param catalogMapper      图标分类 Mapper
     * @param iconMapper         图标 Mapper
     * @param plotMapper         图形 Mapper
     * @param roomMapper         房间 Mapper
     * @param roomLookup         房间读取原语
     * @param accessGuard        准入守卫
     * @param eventService       事件写入入口
     * @param geoValidator       几何校验器（模板图元落库前复用同一套校验）
     * @param objectMapper       JSON 解析器
     * @param maxPlotsPerRoom    单房间图形上限，默认 5000
     */
    public EmgTemplateServiceImpl(EmgRoomTemplateMapper roomTemplateMapper, EmgTextTemplateMapper textTemplateMapper,
                                  EmgCardTemplateMapper cardTemplateMapper, EmgIconCatalogMapper catalogMapper,
                                  EmgIconMapper iconMapper, EmgPlotMapper plotMapper, EmgRoomMapper roomMapper,
                                  EmgRoomLookup roomLookup, EmgRoomAccessGuard accessGuard,
                                  EmgRoomEventService eventService, EmgPlotGeoJsonValidator geoValidator,
                                  ObjectMapper objectMapper,
                                  @Value("${emg.plot.max-per-room:5000}") int maxPlotsPerRoom) {
        this.roomTemplateMapper = roomTemplateMapper;
        this.textTemplateMapper = textTemplateMapper;
        this.cardTemplateMapper = cardTemplateMapper;
        this.catalogMapper = catalogMapper;
        this.iconMapper = iconMapper;
        this.plotMapper = plotMapper;
        this.roomMapper = roomMapper;
        this.roomLookup = roomLookup;
        this.accessGuard = accessGuard;
        this.eventService = eventService;
        this.geoValidator = geoValidator;
        this.objectMapper = objectMapper;
        this.maxPlotsPerRoom = maxPlotsPerRoom;
    }

    /**
     * 事件模板分页（E601）。
     *
     * @param eventType 事件类型，可空
     * @param keyword   名称关键字，可空
     * @param pageNum   页码
     * @param pageSize  每页条数
     * @param viewerId  查看者
     * @return 分页结果
     */
    @Override
    public EmgRoomTemplatePageVo pageRoomTemplate(String eventType, String keyword, Integer pageNum,
                                                  Integer pageSize, Long viewerId) {
        int size = normalizePageSize(pageSize);
        int num = normalizePageNum(pageNum);
        String type = blankToNull(eventType);
        String kw = blankToNull(keyword);
        long total = EmgDataSourceContext.runOnSlave(() -> roomTemplateMapper.countPage(type, kw, viewerId));
        List<EmgRoomTemplate> rows = EmgDataSourceContext.runOnSlave(
                () -> roomTemplateMapper.selectPage(type, kw, viewerId, (num - 1) * size, size));
        List<EmgRoomTemplateVo> vos = new ArrayList<>(rows.size());
        for (EmgRoomTemplate row : rows) {
            vos.add(toRoomTemplateVo(row));
        }
        return new EmgRoomTemplatePageVo(List.copyOf(vos), total, num, size);
    }

    /**
     * 新建事件模板（E602）。
     *
     * @param dto    入参
     * @param userId 操作人
     * @return 模板视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgRoomTemplateVo createRoomTemplate(EmgRoomTemplateUpsertDto dto, Long userId) {
        if (dto == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "入参不能为空");
        }
        Long templateId = writeRoomTemplate(dto, null, userId, false);
        return toRoomTemplateVo(EmgDataSourceContext.runOnSlave(
                () -> roomTemplateMapper.selectById(templateId)));
    }

    /**
     * 更新事件模板（E603）。
     *
     * @param templateId 模板 ID
     * @param dto        入参
     * @param userId     操作人
     * @return 模板视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgRoomTemplateVo updateRoomTemplate(Long templateId, EmgRoomTemplateUpsertDto dto, Long userId) {
        EmgRoomTemplate current = requireRoomTemplate(templateId);
        requireTemplateOwner(current.getScope(), current.getOwnerId(), userId);
        if (dto == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "入参不能为空");
        }
        writeRoomTemplate(dto, current, userId, true);
        return toRoomTemplateVo(EmgDataSourceContext.runOnSlave(() -> roomTemplateMapper.selectById(templateId)));
    }

    /**
     * 删除事件模板（E604）。
     *
     * @param templateId 模板 ID
     * @param userId     操作人
     * @return 被删除的模板 ID
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long deleteRoomTemplate(Long templateId, Long userId) {
        EmgRoomTemplate current = requireRoomTemplate(templateId);
        if ("SYSTEM".equals(current.getScope())) {
            throw new EmgBizException(EmgErrorCode.PERMISSION_DENIED, "系统预置模板不可删除，请改为停用");
        }
        requireTemplateOwner(current.getScope(), current.getOwnerId(), userId);
        long referenced = EmgDataSourceContext.runOnSlave(
                () -> roomTemplateMapper.countReferencedByRoom(templateId));
        if (referenced > 0) {
            throw new EmgBizException(EmgErrorCode.SNAPSHOT_OR_TEMPLATE_FAILED,
                    "模板已被 " + referenced + " 个房间引用，不能删除");
        }
        EmgDataSourceContext.runOnSlave(() -> roomTemplateMapper.deleteById(templateId));
        log.info("事件模板已删除：templateId={}, userId={}", templateId, userId);
        return templateId;
    }

    /**
     * 文本模板分页（E605）。
     *
     * @param textType 类型，可空
     * @param keyword  关键字，可空
     * @param pageNum  页码
     * @param pageSize 每页条数
     * @param viewerId 查看者
     * @return 分页结果
     */
    @Override
    public EmgTextTemplatePageVo pageTextTemplate(String textType, String keyword, Integer pageNum,
                                                  Integer pageSize, Long viewerId) {
        int size = normalizePageSize(pageSize);
        int num = normalizePageNum(pageNum);
        String type = normalizeTextTypeFilter(textType);
        String kw = blankToNull(keyword);
        long total = EmgDataSourceContext.runOnSlave(() -> textTemplateMapper.countPage(type, kw, viewerId));
        List<EmgTextTemplate> rows = EmgDataSourceContext.runOnSlave(
                () -> textTemplateMapper.selectPage(type, kw, viewerId, (num - 1) * size, size));
        List<EmgTextTemplateVo> vos = new ArrayList<>(rows.size());
        for (EmgTextTemplate row : rows) {
            vos.add(toTextTemplateVo(row));
        }
        return new EmgTextTemplatePageVo(List.copyOf(vos), total, num, size);
    }

    /**
     * 新增或更新文本模板（E606）。
     *
     * @param dto    入参
     * @param userId 操作人
     * @return 模板视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgTextTemplateVo saveTextTemplate(EmgTextTemplateUpsertDto dto, Long userId) {
        if (dto == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "入参不能为空");
        }
        if (dto.textTplId() != null) {
            EmgTextTemplate current = EmgDataSourceContext.runOnSlave(
                    () -> textTemplateMapper.selectById(dto.textTplId()));
            if (current == null) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_NOT_FOUND, "文本模板不存在");
            }
            requireTemplateOwner(current.getScope(), current.getOwnerId(), userId);
            EmgTextTemplate update = new EmgTextTemplate();
            update.setTextTplId(dto.textTplId());
            applyTextFields(update, dto, false);
            EmgDataSourceContext.runOnSlave(() -> textTemplateMapper.updateSelective(update));
            return toTextTemplateVo(EmgDataSourceContext.runOnSlave(
                    () -> textTemplateMapper.selectById(dto.textTplId())));
        }
        EmgTextTemplate created = new EmgTextTemplate();
        applyTextFields(created, dto, true);
        created.setScope("PERSONAL");
        created.setOwnerId(userId);
        created.setStatus(dto.status() == null ? "ON" : normalizeStatus(dto.status()));
        EmgDataSourceContext.runOnSlave(() -> textTemplateMapper.insert(created));
        log.info("文本模板已创建：textTplId={}, type={}, userId={}",
                created.getTextTplId(), created.getTextType(), userId);
        return toTextTemplateVo(EmgDataSourceContext.runOnSlave(
                () -> textTemplateMapper.selectById(created.getTextTplId())));
    }

    /**
     * 卡片模板分页（E607）。
     *
     * @param eventType 事件类型，可空
     * @param keyword   关键字，可空
     * @param pageNum   页码
     * @param pageSize  每页条数
     * @param viewerId  查看者
     * @return 分页结果
     */
    @Override
    public EmgCardTemplatePageVo pageCardTemplate(String eventType, String keyword, Integer pageNum,
                                                  Integer pageSize, Long viewerId) {
        int size = normalizePageSize(pageSize);
        int num = normalizePageNum(pageNum);
        String type = blankToNull(eventType);
        String kw = blankToNull(keyword);
        long total = EmgDataSourceContext.runOnSlave(() -> cardTemplateMapper.countPage(type, kw, viewerId));
        List<EmgCardTemplate> rows = EmgDataSourceContext.runOnSlave(
                () -> cardTemplateMapper.selectPage(type, kw, viewerId, (num - 1) * size, size));
        List<EmgCardTemplateVo> vos = new ArrayList<>(rows.size());
        for (EmgCardTemplate row : rows) {
            vos.add(toCardTemplateVo(row));
        }
        return new EmgCardTemplatePageVo(List.copyOf(vos), total, num, size);
    }

    /**
     * 新增或更新卡片模板（E608）。
     *
     * @param dto    入参
     * @param userId 操作人
     * @return 模板视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgCardTemplateVo saveCardTemplate(EmgCardTemplateUpsertDto dto, Long userId) {
        if (dto == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "入参不能为空");
        }
        validateCardFields(dto.fields());
        String jumpUrl = validateJumpUrlTemplate(dto.jumpUrlTpl());
        String fieldsJson = toJson(dto.fields());
        if (dto.cardTplId() != null) {
            EmgCardTemplate current = EmgDataSourceContext.runOnSlave(
                    () -> cardTemplateMapper.selectById(dto.cardTplId()));
            if (current == null) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_NOT_FOUND, "卡片模板不存在");
            }
            requireTemplateOwner(current.getScope(), current.getOwnerId(), userId);
            EmgCardTemplate update = new EmgCardTemplate();
            update.setCardTplId(dto.cardTplId());
            if (dto.tplName() != null) {
                update.setTplName(requireText(dto.tplName(), "模板名称", 64));
            }
            if (dto.eventType() != null) {
                update.setEventType(blankToNull(dto.eventType()));
            }
            update.setFields(fieldsJson);
            update.setJumpUrlTpl(jumpUrl);
            if (dto.status() != null) {
                update.setStatus(normalizeStatus(dto.status()));
            }
            EmgDataSourceContext.runOnSlave(() -> cardTemplateMapper.updateSelective(update));
            return toCardTemplateVo(EmgDataSourceContext.runOnSlave(
                    () -> cardTemplateMapper.selectById(dto.cardTplId())));
        }
        EmgCardTemplate created = new EmgCardTemplate();
        created.setTplName(requireText(dto.tplName(), "模板名称", 64));
        created.setEventType(blankToNull(dto.eventType()));
        created.setFields(fieldsJson);
        created.setJumpUrlTpl(jumpUrl);
        created.setScope("PERSONAL");
        created.setOwnerId(userId);
        created.setStatus(dto.status() == null ? "ON" : normalizeStatus(dto.status()));
        EmgDataSourceContext.runOnSlave(() -> cardTemplateMapper.insert(created));
        log.info("卡片模板已创建：cardTplId={}, userId={}", created.getCardTplId(), userId);
        return toCardTemplateVo(EmgDataSourceContext.runOnSlave(
                () -> cardTemplateMapper.selectById(created.getCardTplId())));
    }

    /**
     * 模板应用到房间（E609）。
     *
     * @param dto          入参
     * @param userId       操作人
     * @param operatorName 操作人姓名
     * @return 应用结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgTemplateApplyVo apply(EmgTemplateApplyDto dto, Long userId, String operatorName) {
        if (dto == null || dto.templateId() == null || dto.roomNo() == null || dto.roomNo().isBlank()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "roomNo 与 templateId 不能为空");
        }
        EmgRoom room = requireWritableRoom(dto.roomNo(), userId, EmgMemberPerm.EDIT);
        EmgRoomTemplate template = requireApplicableTemplate(dto.templateId());
        List<TemplatePlot> plots = parseTemplatePlots(template);
        List<UUID> ids = new ArrayList<>(plots.size());
        for (TemplatePlot plot : plots) {
            ids.add(plot.plotId(room.getRoomId(), template.getTemplateId()));
        }
        Set<UUID> existing = new HashSet<>();
        if (!ids.isEmpty()) {
            existing.addAll(EmgDataSourceContext.runOnSlave(
                    () -> plotMapper.selectExistingPlotIds(room.getRoomId(), ids)));
        }
        long active = EmgDataSourceContext.runOnSlave(() -> plotMapper.countActiveByRoom(room.getRoomId()));
        long pending = ids.stream().filter(id -> !existing.contains(id)).count();
        if (active + pending > maxPlotsPerRoom) {
            throw new EmgBizException(EmgErrorCode.PLOT_LIMIT_EXCEEDED,
                    "应用模板后图形数将超过上限 " + maxPlotsPerRoom);
        }
        Map<String, Long> iconIndex = iconIndex();
        List<UUID> created = new ArrayList<>(ids.size());
        for (TemplatePlot plot : plots) {
            UUID plotId = plot.plotId(room.getRoomId(), template.getTemplateId());
            if (existing.contains(plotId)) {
                continue;
            }
            EmgPlot entity = new EmgPlot();
            entity.setPlotId(plotId);
            entity.setRoomId(room.getRoomId());
            entity.setPlotType(plot.plotType());
            entity.setGeom(plot.normalizedGeom(geoValidator));
            entity.setIconId(plot.iconId(iconIndex));
            entity.setStyle(plot.styleJson(template, objectMapper));
            entity.setZindex(plot.zindex());
            entity.setLocked(Boolean.FALSE);
            entity.setVisible(plot.visible());
            entity.setPermScope("PUBLIC");
            entity.setVersionNo(1);
            entity.setCreatedBy(userId);
            entity.setDeleted(Boolean.FALSE);
            EmgPlot row = entity;
            EmgDataSourceContext.runOnSlave(() -> plotMapper.insert(row));
            created.add(plotId);
        }
        EmgRoom update = new EmgRoom();
        update.setRoomId(room.getRoomId());
        update.setTemplateId(template.getTemplateId());
        EmgDataSourceContext.runOnSlave(() -> roomMapper.updateSelective(update));
        int skipped = plots.size() - created.size();
        long seq = 0L;
        if (!created.isEmpty()) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("templateId", template.getTemplateId());
            payload.put("plotIds", created.stream().map(UUID::toString).toList());
            payload.put("appliedCount", created.size());
            payload.put("skippedCount", skipped);
            payload.put("skipped", skipped);
            // 应用模板改变的是房间的图元集合：opType 记 UPDATE（详设 §6.7 正文），
            // 消息类型用 PLOT_ADD，客户端按「新增图形」处理这批图元即可。
            seq = eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(), null,
                    EmgPlotOpType.UPDATE, userId, operatorName, null, toJson(payload),
                    EmgWsMessageType.PLOT_ADD, payload));
        }
        log.info("模板已应用：roomNo={}, templateId={}, applied={}, skipped={}",
                dto.roomNo(), template.getTemplateId(), created.size(), skipped);
        return new EmgTemplateApplyVo(room.getRoomNo(), template.getTemplateId(), created.size(), skipped,
                List.copyOf(created), seq);
    }

    /**
     * 应用预览（E610）。
     *
     * <p>不落库：只返回「将加载的图标分类、图层结构与配色」，并按确定性主键算出
     * 已存在多少同源图元，让前端能提示「应用将跳过 N 个」。</p>
     *
     * @param roomNo     房间号
     * @param templateId 模板 ID
     * @param userId     查看者
     * @return 预览结构
     */
    @Override
    public EmgTemplatePreviewVo preview(String roomNo, Long templateId, Long userId) {
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomMember me = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireReadable(room, me);
        EmgRoomTemplate template = requireApplicableTemplate(templateId);
        List<TemplatePlot> plots = parseTemplatePlots(template);
        List<UUID> ids = new ArrayList<>(plots.size());
        for (TemplatePlot plot : plots) {
            ids.add(plot.plotId(room.getRoomId(), template.getTemplateId()));
        }
        int existingCount = 0;
        if (!ids.isEmpty()) {
            Set<UUID> existing = new HashSet<>(EmgDataSourceContext.runOnSlave(
                    () -> plotMapper.selectExistingPlotIds(room.getRoomId(), ids)));
            for (UUID id : ids) {
                if (existing.contains(id)) {
                    existingCount++;
                }
            }
        }
        return new EmgTemplatePreviewVo(template.getTemplateId(), template.getTemplateName(),
                template.getEventType(), catalogTree(template.getIconCategoryId(), userId),
                layersOf(template), colorSchemeOf(template), plots.size(), existingCount);
    }

    /**
     * 写入事件模板（新增或更新）。
     *
     * @param dto      入参
     * @param current  当前模板（新增时为 null）
     * @param userId   操作人
     * @param isUpdate 是否更新
     * @return 模板 ID（新增时为新生成的主键）
     */
    private Long writeRoomTemplate(EmgRoomTemplateUpsertDto dto, EmgRoomTemplate current, Long userId,
                                   boolean isUpdate) {
        boolean isDefault = Boolean.TRUE.equals(dto.isDefault());
        if (isUpdate) {
            EmgRoomTemplate update = new EmgRoomTemplate();
            update.setTemplateId(current.getTemplateId());
            if (dto.templateName() != null) {
                update.setTemplateName(requireText(dto.templateName(), "模板名称", 64));
            }
            if (dto.eventType() != null) {
                update.setEventType(requireText(dto.eventType(), "事件类型", 32));
            }
            if (dto.iconCategoryId() != null) {
                requireCatalog(dto.iconCategoryId());
                update.setIconCategoryId(dto.iconCategoryId());
            }
            if (dto.layerSchema() != null) {
                parseSchemaPlots(dto.layerSchema());
                update.setLayerSchema(toJson(dto.layerSchema()));
            }
            if (dto.colorScheme() != null) {
                update.setColorScheme(toJson(dto.colorScheme()));
            }
            if (dto.isDefault() != null) {
                if (isDefault && "PERSONAL".equals(current.getScope())) {
                    throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID,
                            "个人模板不能设为默认模板（默认模板由系统预置提供）");
                }
                update.setIsDefault(isDefault);
            }
            if (dto.status() != null) {
                update.setStatus(normalizeStatus(dto.status()));
            }
            if (isDefault) {
                String effectiveType = dto.eventType() == null ? current.getEventType() : dto.eventType().trim();
                EmgDataSourceContext.runOnSlave(
                        () -> roomTemplateMapper.clearDefault(effectiveType, current.getTemplateId()));
            }
            EmgDataSourceContext.runOnSlave(() -> roomTemplateMapper.updateSelective(update));
            return current.getTemplateId();
        }
        EmgRoomTemplate created = new EmgRoomTemplate();
        created.setTemplateName(requireText(dto.templateName(), "模板名称", 64));
        created.setEventType(requireText(dto.eventType(), "事件类型", 32));
        if (dto.iconCategoryId() != null) {
            requireCatalog(dto.iconCategoryId());
            created.setIconCategoryId(dto.iconCategoryId());
        }
        if (dto.layerSchema() != null) {
            parseSchemaPlots(dto.layerSchema());
        }
        created.setLayerSchema(dto.layerSchema() == null ? "{}" : toJson(dto.layerSchema()));
        created.setColorScheme(dto.colorScheme() == null ? "{}" : toJson(dto.colorScheme()));
        // 接口创建的模板一律 PERSONAL：系统预置模板只能随迁移脚本发布（见类注释）。
        // PERSONAL 不能设为默认——默认模板是「全局初值」，个人默认会让同类型出现多个默认，
        // 库层的部分唯一索引（scope='SYSTEM'）也无法约束它，因此在入口直接拒绝。
        if (isDefault) {
            throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID,
                    "个人模板不能设为默认模板（默认模板由系统预置提供）");
        }
        created.setIsDefault(Boolean.FALSE);
        created.setScope("PERSONAL");
        created.setOwnerId(userId);
        created.setStatus(dto.status() == null ? "ON" : normalizeStatus(dto.status()));
        EmgDataSourceContext.runOnSlave(() -> roomTemplateMapper.insert(created));
        log.info("事件模板已创建：templateId={}, eventType={}, userId={}",
                created.getTemplateId(), created.getEventType(), userId);
        return created.getTemplateId();
    }

    /**
     * 读取并校验模板可应用。
     *
     * @param templateId 模板 ID
     * @return 模板
     */
    private EmgRoomTemplate requireApplicableTemplate(Long templateId) {
        EmgRoomTemplate template = requireRoomTemplate(templateId);
        if (!"ON".equals(template.getStatus())) {
            throw new EmgBizException(EmgErrorCode.TEMPLATE_NOT_FOUND, "模板已停用，不能再被新房间选择");
        }
        return template;
    }

    /**
     * 读取必需的事件模板。
     *
     * @param templateId 模板 ID
     * @return 模板
     */
    private EmgRoomTemplate requireRoomTemplate(Long templateId) {
        if (templateId == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "templateId 不能为空");
        }
        EmgRoomTemplate template = EmgDataSourceContext.runOnSlave(
                () -> roomTemplateMapper.selectById(templateId));
        if (template == null) {
            throw new EmgBizException(EmgErrorCode.TEMPLATE_NOT_FOUND);
        }
        return template;
    }

    /**
     * 校验模板维护权限：个人模板仅属主可维护。
     *
     * <p>系统模板的维护入口属管理端（需要平台角色判定），本模块不提供，
     * 因此这里对 PERSONAL 之外的模板不做拦截——删除接口已单独拒绝 SYSTEM。</p>
     *
     * @param scope   作用域
     * @param ownerId 属主
     * @param userId  操作人
     */
    private void requireTemplateOwner(String scope, Long ownerId, Long userId) {
        if ("PERSONAL".equals(scope) && !Objects.equals(ownerId, userId)) {
            throw new EmgBizException(EmgErrorCode.PERMISSION_DENIED, "个人模板仅属主可维护");
        }
    }

    /**
     * 应用文本模板字段。
     *
     * @param target   目标实体
     * @param dto      入参
     * @param isCreate 是否新增
     */
    private void applyTextFields(EmgTextTemplate target, EmgTextTemplateUpsertDto dto, boolean isCreate) {
        EmgTextType type = null;
        if (dto.textType() != null) {
            type = EmgTextType.fromCode(dto.textType())
                    .orElseThrow(() -> new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID,
                            "文本类型必须是 TITLE/NOTE/LABEL/MAPNAME"));
        } else if (isCreate) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "文本类型不能为空");
        }
        if (type != null) {
            target.setTextType(type.name());
        }
        if (dto.tplName() != null) {
            target.setTplName(requireText(dto.tplName(), "模板名称", 64));
        } else if (isCreate) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "模板名称不能为空");
        }
        if (dto.fontFamily() != null) {
            if (!ALLOWED_FONTS.contains(dto.fontFamily())) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID,
                        "字体不在受限集合内：" + dto.fontFamily() + "，可选 " + ALLOWED_FONTS);
            }
            target.setFontFamily(dto.fontFamily());
        } else if (isCreate) {
            target.setFontFamily("思源黑体");
        }
        if (dto.fontSize() != null) {
            if (dto.fontSize() < MIN_FONT_SIZE || dto.fontSize() > MAX_FONT_SIZE) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID,
                        "字号应在 " + MIN_FONT_SIZE + "—" + MAX_FONT_SIZE + " 之间");
            }
            target.setFontSize(dto.fontSize());
        } else if (isCreate) {
            target.setFontSize(type == null ? 14 : type.getDefaultFontSize());
        }
        if (dto.fontColor() != null) {
            target.setFontColor(requireColor(dto.fontColor(), "字体颜色"));
        } else if (isCreate) {
            target.setFontColor("#FFFFFF");
        }
        if (dto.borderStyle() != null) {
            String border = dto.borderStyle().trim().toUpperCase(Locale.ROOT);
            if (!List.of("SOLID", "DASHED", "NONE").contains(border)) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, "边框样式必须是 SOLID/DASHED/NONE");
            }
            target.setBorderStyle(border);
        }
        if (dto.bgColor() != null) {
            target.setBgColor(requireColor(dto.bgColor(), "背景颜色"));
        }
        if (dto.bgAlpha() != null) {
            if (dto.bgAlpha() < 0 || dto.bgAlpha() > 100) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, "背景透明度应在 0—100 之间");
            }
            target.setBgAlpha(dto.bgAlpha());
        } else if (isCreate) {
            target.setBgAlpha(60);
        }
        if (dto.align() != null) {
            target.setAlign(normalizeAlign(dto.align()));
        } else if (isCreate) {
            target.setAlign(type == null ? "LEFT" : type.getDefaultAlign());
        }
    }

    /**
     * 校验卡片字段定义。
     *
     * @param fields 字段列表
     */
    private void validateCardFields(List<Map<String, Object>> fields) {
        if (fields == null || fields.size() < MIN_CARD_FIELDS) {
            throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, "卡片字段至少 1 个");
        }
        if (fields.size() > MAX_CARD_FIELDS) {
            throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID,
                    "卡片字段最多 " + MAX_CARD_FIELDS + " 个（§4.4 表 4-5）");
        }
        Set<String> keys = new HashSet<>();
        for (Map<String, Object> field : fields) {
            if (field == null) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, "字段定义不能为空");
            }
            Object key = field.get("key");
            if (key == null || String.valueOf(key).isBlank()) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, "字段 key 不能为空");
            }
            if (!keys.add(String.valueOf(key))) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, "字段 key 重复：" + key);
            }
            Object label = field.get("label");
            if (label == null || String.valueOf(label).isBlank()) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, "字段显示名不能为空");
            }
            String labelText = String.valueOf(label);
            if (labelText.length() < MIN_CARD_LABEL || labelText.length() > MAX_CARD_LABEL) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID,
                        "字段显示名应为 " + MIN_CARD_LABEL + "—" + MAX_CARD_LABEL + " 字：" + labelText);
            }
            EmgCardFieldSource fieldSource = EmgCardFieldSource.fromCode(
                    field.get("source") == null ? null : String.valueOf(field.get("source")))
                    .orElseThrow(() -> new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID,
                            "字段来源必须是 static/api/geom：" + key));
            if (fieldSource == EmgCardFieldSource.STATIC && field.get("value") == null) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID,
                        "source=static 的字段必须给 value：" + key);
            }
            if (fieldSource == EmgCardFieldSource.GEOM && field.get("pathExpr") == null) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID,
                        "source=geom 的字段必须给 pathExpr：" + key);
            }
        }
    }

    /**
     * 校验跳转地址模板。
     *
     * @param template 模板
     * @return 合法模板或 null
     */
    private String validateJumpUrlTemplate(String template) {
        if (template == null || template.isBlank()) {
            return null;
        }
        String probe = PLACEHOLDER_REF.matcher(template).replaceAll("x");
        if (INTERNAL_PATH.matcher(probe).matches() || HTTPS_URL.matcher(probe).matches()) {
            return template.trim();
        }
        throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID,
                "跳转地址只允许站内相对路径或 https 绝对地址");
    }

    /**
     * 解析模板图层结构中的图元清单。
     *
     * @param template 模板
     * @return 图元清单
     */
    private List<TemplatePlot> parseTemplatePlots(EmgRoomTemplate template) {
        Map<String, Object> schema = parseMap(template.getLayerSchema());
        return toTemplatePlots(schema.get("layers"));
    }

    /**
     * 解析入参里的图层结构并校验图元定义（写库前调用）。
     *
     * @param layerSchema 图层结构
     * @return 图元清单
     */
    private List<TemplatePlot> parseSchemaPlots(Map<String, Object> layerSchema) {
        List<TemplatePlot> plots = toTemplatePlots(layerSchema.get("layers"));
        Set<String> layerKeys = new HashSet<>();
        for (Object layer : safeList(layerSchema.get("layers"))) {
            if (!(layer instanceof Map<?, ?> map)) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, "layers 元素必须是对象");
            }
            Object key = map.get("key");
            if (key == null || String.valueOf(key).isBlank()) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, "图层 key 不能为空");
            }
            if (!layerKeys.add(String.valueOf(key))) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, "图层 key 重复：" + key);
            }
        }
        return plots;
    }

    /**
     * 把 layers 转成图元清单并校验必填项。
     *
     * @param layers 图层结构
     * @return 图元清单
     */
    @SuppressWarnings("unchecked")
    private List<TemplatePlot> toTemplatePlots(Object layers) {
        List<TemplatePlot> plots = new ArrayList<>();
        int layerIndex = 0;
        for (Object layer : safeList(layers)) {
            layerIndex++;
            if (!(layer instanceof Map<?, ?> layerMap)) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, "layers 元素必须是对象");
            }
            String layerKey = layerMap.get("key") == null ? "L" + layerIndex : String.valueOf(layerMap.get("key"));
            boolean layerVisible = !(layerMap.get("visible") instanceof Boolean bool) || bool;
            int plotIndex = 0;
            for (Object item : safeList(layerMap.get("plots"))) {
                plotIndex++;
                if (!(item instanceof Map<?, ?> map)) {
                    throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, "plots 元素必须是对象");
                }
                Map<String, Object> plotMap = (Map<String, Object>) map;
                String plotKey = plotMap.get("key") == null ? "P" + plotIndex : String.valueOf(plotMap.get("key"));
                String plotType = plotMap.get("plotType") == null ? null : String.valueOf(plotMap.get("plotType"));
                if (plotType == null || EmgPlotType.fromCode(plotType).isEmpty()) {
                    throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID,
                            "模板图元类型非法：" + layerKey + "/" + plotKey);
                }
                Object geom = plotMap.get("geom");
                if (geom == null) {
                    throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID,
                            "模板图元缺少 geom：" + layerKey + "/" + plotKey);
                }
                Integer zindex = null;
                if (plotMap.get("zindex") != null) {
                    try {
                        zindex = Integer.valueOf(String.valueOf(plotMap.get("zindex")));
                    } catch (NumberFormatException e) {
                        throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID,
                                "模板图元层级必须是整数：" + layerKey + "/" + plotKey);
                    }
                }
                Map<String, Object> style = plotMap.get("style") instanceof Map<?, ?> styleMap
                        ? (Map<String, Object>) styleMap : null;
                String iconCode = plotMap.get("iconCode") == null ? null : String.valueOf(plotMap.get("iconCode"));
                boolean visibleFlag = !(plotMap.get("visible") instanceof Boolean bool) || bool;
                plots.add(new TemplatePlot(layerKey, plotKey, plotType, geom, style, zindex,
                        layerVisible && visibleFlag, iconCode));
            }
        }
        return plots;
    }

    /**
     * 构造图标编码索引（一次分页查询，避免逐条查图标）。
     *
     * @return 编码 → 图标 ID
     */
    private Map<String, Long> iconIndex() {
        Map<String, Long> index = new HashMap<>();
        List<EmgIconCatalog> catalogs = EmgDataSourceContext.runOnSlave(catalogMapper::selectEnabled);
        for (EmgIconCatalog catalog : catalogs) {
            List<EmgIcon> icons = EmgDataSourceContext.runOnSlave(
                    () -> iconMapper.selectPage(catalog.getCategoryId(), null, null, "ON", 0, MAX_PAGE_SIZE));
            for (EmgIcon icon : icons) {
                index.putIfAbsent(icon.getIconCode(), icon.getIconId());
            }
        }
        return index;
    }

    /**
     * 构造分类子树（预览用）。
     *
     * @param categoryId 根分类 ID（可空表示全部）
     * @param viewerId   查看者
     * @return 分类节点
     */
    private List<EmgIconCatalogNodeVo> catalogTree(Long categoryId, Long viewerId) {
        List<EmgIconCatalog> catalogs = EmgDataSourceContext.runOnSlave(catalogMapper::selectEnabled);
        List<EmgIconCatalogNodeVo> nodes = new ArrayList<>();
        for (EmgIconCatalog catalog : catalogs) {
            if (categoryId != null && !categoryId.equals(catalog.getCategoryId())
                    && !categoryId.equals(catalog.getParentId())) {
                continue;
            }
            if ("PERSONAL".equals(catalog.getScope()) && !Objects.equals(catalog.getOwnerId(), viewerId)) {
                continue;
            }
            nodes.add(new EmgIconCatalogNodeVo(catalog.getCategoryId(), catalog.getParentId(),
                    catalog.getCategoryName(), catalog.getCategoryCode(), catalog.getSortNo(),
                    catalog.getStatus(), List.of()));
        }
        return List.copyOf(nodes);
    }

    /**
     * 读取图层结构。
     *
     * @param template 模板
     * @return 图层列表
     */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> layersOf(EmgRoomTemplate template) {
        Map<String, Object> schema = parseMap(template.getLayerSchema());
        List<Map<String, Object>> layers = new ArrayList<>();
        for (Object layer : safeList(schema.get("layers"))) {
            if (layer instanceof Map<?, ?> map) {
                layers.add((Map<String, Object>) map);
            }
        }
        return List.copyOf(layers);
    }

    /**
     * 读取配色方案。
     *
     * @param template 模板
     * @return 配色（可能为空 Map）
     */
    private Map<String, Object> colorSchemeOf(EmgRoomTemplate template) {
        return parseMap(template.getColorScheme());
    }

    /**
     * 解析 JSON 对象。
     *
     * @param json JSON 文本
     * @return Map；空或解析失败返回空 Map
     */
    private Map<String, Object> parseMap(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> map = objectMapper.readValue(json,
                    new TypeReference<LinkedHashMap<String, Object>>() { });
            return map == null ? new LinkedHashMap<>() : map;
        } catch (Exception e) {
            log.warn("JSON 解析失败，按空对象处理：{}", e.getMessage());
            return new LinkedHashMap<>();
        }
    }

    /**
     * 安全地把对象当列表。
     *
     * @param value 对象
     * @return 列表
     */
    private List<?> safeList(Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    /**
     * 校验分类存在。
     *
     * @param categoryId 分类 ID
     */
    private void requireCatalog(Long categoryId) {
        EmgIconCatalog catalog = EmgDataSourceContext.runOnSlave(() -> catalogMapper.selectById(categoryId));
        if (catalog == null) {
            throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, "引用的图标分类不存在：" + categoryId);
        }
    }

    /**
     * 事件模板实体转视图。
     *
     * @param template 模板
     * @return 视图
     */
    private EmgRoomTemplateVo toRoomTemplateVo(EmgRoomTemplate template) {
        if (template == null) {
            throw new EmgBizException(EmgErrorCode.TEMPLATE_NOT_FOUND);
        }
        return new EmgRoomTemplateVo(template.getTemplateId(), template.getTemplateName(),
                template.getEventType(), template.getIconCategoryId(), parseMap(template.getLayerSchema()),
                parseMap(template.getColorScheme()), template.getIsDefault(), template.getScope(),
                template.getStatus());
    }

    /**
     * 文本模板实体转视图。
     *
     * @param template 模板
     * @return 视图
     */
    private EmgTextTemplateVo toTextTemplateVo(EmgTextTemplate template) {
        if (template == null) {
            throw new EmgBizException(EmgErrorCode.TEMPLATE_NOT_FOUND);
        }
        return new EmgTextTemplateVo(template.getTextTplId(), template.getTplName(), template.getTextType(),
                template.getFontFamily(), template.getFontSize(), template.getFontColor(),
                template.getBorderStyle(), template.getBgColor(), template.getBgAlpha(),
                template.getAlign(), template.getScope(), template.getStatus());
    }

    /**
     * 卡片模板实体转视图。
     *
     * @param template 模板
     * @return 视图
     */
    private EmgCardTemplateVo toCardTemplateVo(EmgCardTemplate template) {
        if (template == null) {
            throw new EmgBizException(EmgErrorCode.TEMPLATE_NOT_FOUND);
        }
        List<Map<String, Object>> fields;
        try {
            fields = template.getFields() == null ? List.of()
                    : objectMapper.readValue(template.getFields(),
                            new TypeReference<List<Map<String, Object>>>() { });
        } catch (Exception e) {
            log.warn("卡片字段解析失败，按空列表返回：{}", e.getMessage());
            fields = List.of();
        }
        return new EmgCardTemplateVo(template.getCardTplId(), template.getTplName(), template.getEventType(),
                fields, template.getJumpUrlTpl(), template.getScope(), template.getStatus());
    }

    /**
     * 要求房间可写并具备指定权限。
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
     * 校验必填文本。
     *
     * @param value 值
     * @param label 字段名
     * @param max   最大长度
     * @return 去空白值
     */
    private String requireText(String value, String label, int max) {
        if (value == null || value.isBlank()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, label + "不能为空");
        }
        String trimmed = value.trim();
        if (trimmed.length() > max) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FIELD_OUT_OF_RANGE,
                    label + "不得超过 " + max + " 字");
        }
        return trimmed;
    }

    /**
     * 校验颜色格式。
     *
     * @param color 颜色
     * @param label 字段名
     * @return 颜色
     */
    private String requireColor(String color, String label) {
        if (!COLOR_PATTERN.matcher(color.trim()).matches()) {
            throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, label + "必须是 #RRGGBB");
        }
        return color.trim();
    }

    /**
     * 归一对齐方式。
     *
     * @param align 入参
     * @return 对齐方式
     */
    private String normalizeAlign(String align) {
        String normalized = align.trim().toUpperCase(Locale.ROOT);
        if (!List.of("LEFT", "CENTER", "RIGHT").contains(normalized)) {
            throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, "对齐方式必须是 LEFT/CENTER/RIGHT");
        }
        return normalized;
    }

    /**
     * 归一状态。
     *
     * @param status 入参
     * @return ON/OFF
     */
    private String normalizeStatus(String status) {
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        if (!"ON".equals(normalized) && !"OFF".equals(normalized)) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "状态只能是 ON 或 OFF");
        }
        return normalized;
    }

    /**
     * 归一文本类型筛选。
     *
     * @param textType 入参
     * @return 类型名；空返回 null
     */
    private String normalizeTextTypeFilter(String textType) {
        if (textType == null || textType.isBlank()) {
            return null;
        }
        return EmgTextType.fromCode(textType)
                .orElseThrow(() -> new EmgBizException(EmgErrorCode.PARAM_INVALID,
                        "文本类型必须是 TITLE/NOTE/LABEL/MAPNAME"))
                .name();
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
            throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, "模板内容序列化失败", e);
        }
    }

    /**
     * 模板内的图元定义（应用时按它生成图元）。
     *
     * @param layerKey 图层 key
     * @param plotKey  图元 key
     * @param plotType 图形类型
     * @param geom     GeoJSON 几何（原始对象）
     * @param style    样式
     * @param zindex   层级，可空
     * @param visible  是否可见
     * @param iconCode 图标编码，可空
     */
    private record TemplatePlot(String layerKey, String plotKey, String plotType, Object geom,
                                Map<String, Object> style, Integer zindex, boolean visible, String iconCode) {

        /**
         * 派生确定性图形 UUID（幂等键）。
         *
         * @param roomId     房间 ID
         * @param templateId 模板 ID
         * @return 图形 UUID
         */
        UUID plotId(Long roomId, Long templateId) {
            String seed = roomId + ":" + templateId + ":" + layerKey + ":" + plotKey;
            return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
        }

        /**
         * 校验并规范化几何（复用标绘域同一套校验器）。
         *
         * @param validator 几何校验器
         * @return 规范化后的 GeoJSON 文本
         */
        String normalizedGeom(EmgPlotGeoJsonValidator validator) {
            EmgPlotType type = EmgPlotType.fromCode(plotType)
                    .orElseThrow(() -> new EmgBizException(EmgErrorCode.PLOT_TYPE_UNSUPPORTED,
                            "不支持的图形类型：" + plotType));
            return validator.validate(type, jsonNode(geom));
        }

        /**
         * 解析图标 ID。
         *
         * @param index 编码索引
         * @return 图标 ID；未命中返回 null
         */
        Long iconId(Map<String, Long> index) {
            return iconCode == null ? null : index.get(iconCode);
        }

        /**
         * 生成图形样式：模板配色 + 图元样式 + 来源标记。
         *
         * <p>{@code tplId/tplKey/layerKey} 是溯源字段：模板应用后用户可能改名或改样式，
         * 保留这三个键才能在「这个图元是哪个模板生成的」这一问题上给出答案，
         * 也是 E610 预览能算出「已存在多少个同源图元」的依据。</p>
         *
         * @param template     模板
         * @param objectMapper JSON 序列化器
         * @return 样式 JSON
         */
        String styleJson(EmgRoomTemplate template, ObjectMapper objectMapper) {
            Map<String, Object> merged = new LinkedHashMap<>();
            try {
                if (template.getColorScheme() != null && !template.getColorScheme().isBlank()) {
                    Map<String, Object> scheme = objectMapper.readValue(template.getColorScheme(),
                            new TypeReference<LinkedHashMap<String, Object>>() { });
                    if (scheme != null) {
                        merged.putAll(scheme);
                    }
                }
            } catch (Exception e) {
                // 配色非法只影响样式初值，不阻断模板应用
                log.debug("模板配色解析失败，按空配色处理：{}", e.getMessage());
            }
            if (style != null) {
                merged.putAll(style);
            }
            merged.put("tplId", template.getTemplateId());
            merged.put("tplKey", plotKey);
            merged.put("layerKey", layerKey);
            try {
                return objectMapper.writeValueAsString(merged);
            } catch (Exception e) {
                throw new EmgBizException(EmgErrorCode.TEMPLATE_FIELD_INVALID, "样式序列化失败", e);
            }
        }

        /**
         * 把任意几何对象转 JsonNode。
         *
         * @param geom 几何
         * @return JsonNode
         */
        private static JsonNode jsonNode(Object geom) {
            if (geom instanceof JsonNode node) {
                return node;
            }
            return MAPPER.convertValue(geom, JsonNode.class);
        }

        /** 仅用于结构转换的 ObjectMapper（与 Spring 单例的 JSON 语义一致） */
        private static final ObjectMapper MAPPER = new ObjectMapper();
    }
}
