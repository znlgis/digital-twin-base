package com.ruoyi.emg.library;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.domain.dto.EmgCardTemplateUpsertDto;
import com.ruoyi.emg.domain.dto.EmgEventAppendCmd;
import com.ruoyi.emg.domain.dto.EmgRoomTemplateUpsertDto;
import com.ruoyi.emg.domain.dto.EmgTemplateApplyDto;
import com.ruoyi.emg.domain.entity.EmgPlot;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.entity.EmgRoomTemplate;
import com.ruoyi.emg.domain.enums.EmgMemberStatus;
import com.ruoyi.emg.domain.enums.EmgPlotOpType;
import com.ruoyi.emg.domain.enums.EmgRoomStatus;
import com.ruoyi.emg.domain.enums.EmgWsMessageType;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgTemplateApplyVo;
import com.ruoyi.emg.domain.vo.EmgTemplatePreviewVo;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 模板服务测试（E601—E610）。
 *
 * <p>覆盖任务书要求的「模板应用幂等 skip 计数」，并补齐预览计数、卡片字段上限（6024）、
 * 系统模板不可删（6008）、停用模板不可应用（6023）与「应用写一条 UPDATE 留痕」。</p>
 *
 * @author 项目实施组
 */
class EmgTemplateServiceImplTest {

    private static final Long ROOM_ID = 1L;
    private static final String ROOM_NO = "FIRE202601130001";
    private static final Long OWNER_ID = 10086L;
    private static final Long TEMPLATE_ID = 61L;

    private final EmgRoomTemplateMapper roomTemplateMapper = mock(EmgRoomTemplateMapper.class);
    private final EmgTextTemplateMapper textTemplateMapper = mock(EmgTextTemplateMapper.class);
    private final EmgCardTemplateMapper cardTemplateMapper = mock(EmgCardTemplateMapper.class);
    private final EmgIconCatalogMapper catalogMapper = mock(EmgIconCatalogMapper.class);
    private final EmgIconMapper iconMapper = mock(EmgIconMapper.class);
    private final EmgPlotMapper plotMapper = mock(EmgPlotMapper.class);
    private final EmgRoomMapper roomMapper = mock(EmgRoomMapper.class);
    private final EmgRoomLookup roomLookup = mock(EmgRoomLookup.class);
    private final EmgRoomEventService eventService = mock(EmgRoomEventService.class);

    private final EmgRoomAccessGuard accessGuard = new EmgRoomAccessGuard();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final EmgPlotGeoJsonValidator geoValidator = new EmgPlotGeoJsonValidator(objectMapper);

    private final EmgTemplateServiceImpl service = new EmgTemplateServiceImpl(roomTemplateMapper,
            textTemplateMapper, cardTemplateMapper, catalogMapper, iconMapper, plotMapper, roomMapper,
            roomLookup, accessGuard, eventService, geoValidator, objectMapper, 5000);

    {
        when(eventService.append(any())).thenReturn(15L);
        when(catalogMapper.selectEnabled()).thenReturn(List.of());
        when(iconMapper.selectPage(any(), any(), any(), any(), any(Integer.class), any(Integer.class)))
                .thenReturn(List.of());
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room());
        when(roomLookup.findMember(ROOM_ID, OWNER_ID)).thenReturn(member());
        when(plotMapper.countActiveByRoom(ROOM_ID)).thenReturn(0L);
    }

    @Test
    @DisplayName("E609：重复应用同一模板时不再新建图元，skippedCount 等于模板图元数")
    void apply_is_idempotent_and_reports_skipped() {
        when(roomTemplateMapper.selectById(TEMPLATE_ID)).thenReturn(template("ON"));
        List<UUID> ids = twoPlotIds();
        // 第一次：库里没有任何同源图元
        when(plotMapper.selectExistingPlotIds(eq(ROOM_ID), anyList())).thenReturn(List.of());
        EmgTemplateApplyVo first = service.apply(new EmgTemplateApplyDto(ROOM_NO, TEMPLATE_ID),
                OWNER_ID, "张三");
        assertThat(first.appliedCount()).isEqualTo(2);
        assertThat(first.skippedCount()).isZero();
        assertThat(first.createdPlotIds()).containsExactlyInAnyOrderElementsOf(ids);

        // 第二次：两个图元都已存在
        when(plotMapper.selectExistingPlotIds(eq(ROOM_ID), anyList())).thenReturn(ids);
        EmgTemplateApplyVo second = service.apply(new EmgTemplateApplyDto(ROOM_NO, TEMPLATE_ID),
                OWNER_ID, "张三");
        assertThat(second.appliedCount()).isZero();
        assertThat(second.skippedCount()).isEqualTo(2);
        assertThat(second.createdPlotIds()).isEmpty();
    }

    @Test
    @DisplayName("E609：应用写一条 opType=UPDATE 的留痕并广播 PLOT_ADD")
    void apply_writes_single_update_trace() {
        when(roomTemplateMapper.selectById(TEMPLATE_ID)).thenReturn(template("ON"));
        when(plotMapper.selectExistingPlotIds(eq(ROOM_ID), anyList())).thenReturn(List.of());
        service.apply(new EmgTemplateApplyDto(ROOM_NO, TEMPLATE_ID), OWNER_ID, "张三");

        ArgumentCaptor<EmgEventAppendCmd> captor = ArgumentCaptor.forClass(EmgEventAppendCmd.class);
        verify(eventService).append(captor.capture());
        EmgEventAppendCmd cmd = captor.getValue();
        assertThat(cmd.opType()).isEqualTo(EmgPlotOpType.UPDATE);
        assertThat(cmd.wsType()).isEqualTo(EmgWsMessageType.PLOT_ADD);
        assertThat(cmd.payload()).containsEntry("appliedCount", 2);
    }

    @Test
    @DisplayName("E609：全部图元都已存在时不写留痕")
    void apply_skips_trace_when_nothing_created() {
        when(roomTemplateMapper.selectById(TEMPLATE_ID)).thenReturn(template("ON"));
        when(plotMapper.selectExistingPlotIds(eq(ROOM_ID), anyList())).thenReturn(twoPlotIds());
        service.apply(new EmgTemplateApplyDto(ROOM_NO, TEMPLATE_ID), OWNER_ID, "张三");
        verify(eventService, never()).append(any());
    }

    @Test
    @DisplayName("E609：模板停用时不能应用（6023）")
    void apply_rejects_disabled_template() {
        when(roomTemplateMapper.selectById(TEMPLATE_ID)).thenReturn(template("OFF"));
        assertThatThrownBy(() -> service.apply(new EmgTemplateApplyDto(ROOM_NO, TEMPLATE_ID),
                OWNER_ID, "张三"))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.TEMPLATE_NOT_FOUND.getCode());
    }

    @Test
    @DisplayName("E610：预览返回图元总数与已存在数量，不落库")
    void preview_counts_existing_plots() {
        when(roomTemplateMapper.selectById(TEMPLATE_ID)).thenReturn(template("ON"));
        List<UUID> ids = twoPlotIds();
        when(plotMapper.selectExistingPlotIds(eq(ROOM_ID), anyList())).thenReturn(List.of(ids.get(0)));

        EmgTemplatePreviewVo preview = service.preview(ROOM_NO, TEMPLATE_ID, OWNER_ID);
        assertThat(preview.plotCount()).isEqualTo(2);
        assertThat(preview.existingPlotCount()).isEqualTo(1);
        assertThat(preview.layers()).isNotEmpty();
        verify(plotMapper, never()).insert(any());
    }

    @Test
    @DisplayName("E608：卡片字段超过 12 个返回 6024")
    void save_card_rejects_too_many_fields() {
        List<Map<String, Object>> fields = new ArrayList<>();
        for (int i = 0; i < 13; i++) {
            fields.add(Map.of("key", "f" + i, "label", "字段" + i, "source", "static", "value", "x"));
        }
        assertThatThrownBy(() -> service.saveCardTemplate(new EmgCardTemplateUpsertDto(null,
                "卡片", "FIRE", fields, null, null), OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.TEMPLATE_FIELD_INVALID.getCode());
    }

    @Test
    @DisplayName("E608：卡片跳转地址含外链协议返回 6024")
    void save_card_rejects_illegal_jump_url() {
        List<Map<String, Object>> fields = List.of(Map.of("key", "name", "label", "名称",
                "source", "static", "value", "x"));
        assertThatThrownBy(() -> service.saveCardTemplate(new EmgCardTemplateUpsertDto(null,
                "卡片", "FIRE", fields, "javascript:alert(1)", null), OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.TEMPLATE_FIELD_INVALID.getCode());
    }

    @Test
    @DisplayName("E604：系统预置模板不可删除（6008）")
    void delete_rejects_system_template() {
        EmgRoomTemplate system = template("ON");
        system.setScope("SYSTEM");
        when(roomTemplateMapper.selectById(TEMPLATE_ID)).thenReturn(system);
        assertThatThrownBy(() -> service.deleteRoomTemplate(TEMPLATE_ID, OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.PERMISSION_DENIED.getCode());
        verify(roomTemplateMapper, never()).deleteById(TEMPLATE_ID);
    }

    @Test
    @DisplayName("E604：被房间引用的模板不可删除（6119）")
    void delete_rejects_referenced_template() {
        EmgRoomTemplate personal = template("ON");
        // 个人模板（属主本人）才会走到「被引用」判定；系统模板先被 6008 拦住
        personal.setScope("PERSONAL");
        personal.setOwnerId(OWNER_ID);
        when(roomTemplateMapper.selectById(TEMPLATE_ID)).thenReturn(personal);
        when(roomTemplateMapper.countReferencedByRoom(TEMPLATE_ID)).thenReturn(2L);
        assertThatThrownBy(() -> service.deleteRoomTemplate(TEMPLATE_ID, OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.SNAPSHOT_OR_TEMPLATE_FAILED.getCode());
    }

    @Test
    @DisplayName("E602：通过接口创建的模板一律为 PERSONAL，默认标识被拒绝")
    void create_room_template_is_personal_and_not_default() {
        when(roomTemplateMapper.insert(any(EmgRoomTemplate.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, EmgRoomTemplate.class).setTemplateId(TEMPLATE_ID);
            return 1;
        });
        when(roomTemplateMapper.selectById(TEMPLATE_ID)).thenReturn(template("ON"));
        EmgTemplateApplyVo ignored = null;

        EmgRoomTemplateUpsertDto dto = new EmgRoomTemplateUpsertDto(null, "火灾模板", "FIRE", null,
                Map.of("layers", List.of(Map.of("key", "L1", "name", "分组",
                        "plots", List.of(Map.of("key", "P1", "name", "点", "plotType", "ICON",
                                "geom", Map.of("type", "Point", "coordinates", List.of(120.1, 30.2))))))),
                Map.of("primary", "#FF3B30"), Boolean.TRUE, null);
        // 个人模板不允许设为默认：抛出 6024
        assertThatThrownBy(() -> service.createRoomTemplate(dto, OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.TEMPLATE_FIELD_INVALID.getCode());
    }

    /**
     * 构造两层、两个图元的模板。
     *
     * @param status 状态
     * @return 模板
     */
    private EmgRoomTemplate template(String status) {
        EmgRoomTemplate template = new EmgRoomTemplate();
        template.setTemplateId(TEMPLATE_ID);
        template.setTemplateName("火灾模板");
        template.setEventType("FIRE");
        template.setScope("SYSTEM");
        template.setStatus(status);
        template.setIsDefault(Boolean.TRUE);
        template.setColorScheme("{\"primary\":\"#FF3B30\"}");
        template.setLayerSchema("{\"layers\":[{\"key\":\"L1\",\"name\":\"重点目标\",\"plots\":["
                + "{\"key\":\"P1\",\"plotType\":\"ICON\",\"geom\":{\"type\":\"Point\","
                + "\"coordinates\":[120.1,30.2]}},"
                + "{\"key\":\"P2\",\"plotType\":\"ICON\",\"geom\":{\"type\":\"Point\","
                + "\"coordinates\":[120.2,30.3]}}]}]}");
        return template;
    }

    /**
     * 计算模板两个图元的确定性主键（与实现同一公式）。
     *
     * @return 主键列表
     */
    private List<UUID> twoPlotIds() {
        return List.of(
                UUID.nameUUIDFromBytes((ROOM_ID + ":" + TEMPLATE_ID + ":L1:P1")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                UUID.nameUUIDFromBytes((ROOM_ID + ":" + TEMPLATE_ID + ":L1:P2")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    /**
     * 房间。
     *
     * @return 房间
     */
    private EmgRoom room() {
        EmgRoom room = new EmgRoom();
        room.setRoomId(ROOM_ID);
        room.setRoomNo(ROOM_NO);
        room.setOwnerId(OWNER_ID);
        room.setStatus(EmgRoomStatus.OPEN.name());
        room.setEventType("FIRE");
        return room;
    }

    /**
     * 房主成员。
     *
     * @return 成员
     */
    private EmgRoomMember member() {
        EmgRoomMember member = new EmgRoomMember();
        member.setRoomId(ROOM_ID);
        member.setUserId(OWNER_ID);
        member.setPerm("EDIT");
        member.setStatus(EmgMemberStatus.ACTIVE.name());
        return member;
    }
}
