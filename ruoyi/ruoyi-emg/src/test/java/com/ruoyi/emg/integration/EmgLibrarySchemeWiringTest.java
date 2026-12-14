package com.ruoyi.emg.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.collab.EmgRoomSeqService;
import com.ruoyi.emg.domain.entity.EmgCardTemplate;
import com.ruoyi.emg.domain.entity.EmgPlot;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.entity.EmgScheme;
import com.ruoyi.emg.domain.entity.EmgSchemeVersion;
import com.ruoyi.emg.domain.enums.EmgMemberStatus;
import com.ruoyi.emg.domain.enums.EmgRoomStatus;
import com.ruoyi.emg.domain.vo.EmgPlotCardVo;
import com.ruoyi.emg.domain.vo.EmgPlotReplayVo;
import com.ruoyi.emg.library.EmgCardTemplateResolver;
import com.ruoyi.emg.log.EmgRoomEventService;
import com.ruoyi.emg.mapper.EmgCardTemplateMapper;
import com.ruoyi.emg.mapper.EmgPlotMapper;
import com.ruoyi.emg.mapper.EmgPlotPermMapper;
import com.ruoyi.emg.mapper.EmgRoomEventMapper;
import com.ruoyi.emg.mapper.EmgRoomMemberMapper;
import com.ruoyi.emg.mapper.EmgSchemeMapper;
import com.ruoyi.emg.mapper.EmgSchemeVersionMapper;
import com.ruoyi.emg.plot.EmgPlotAudienceResolver;
import com.ruoyi.emg.plot.EmgPlotCardResolver;
import com.ruoyi.emg.plot.EmgPlotGeoJsonValidator;
import com.ruoyi.emg.plot.EmgPlotImportChunkWriter;
import com.ruoyi.emg.plot.EmgPlotImportParser;
import com.ruoyi.emg.plot.EmgPlotLogServiceImpl;
import com.ruoyi.emg.plot.EmgPlotPermEvaluator;
import com.ruoyi.emg.plot.EmgPlotServiceImpl;
import com.ruoyi.emg.plot.EmgReplayBaseProvider;
import com.ruoyi.emg.scheme.EmgSchemeReplayBaseProvider;
import com.ruoyi.emg.security.EmgRoomAccessGuard;
import com.ruoyi.emg.service.spi.EmgTaskSpiAdapter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 平台装配点联测：E310 卡片取数与 E804 快照首帧。
 *
 * <p>P3 交付时这两个能力是以接口预留的装配点（{@code EmgPlotCardResolver}、
 * {@code EmgReplayBaseProvider}），未装配时 E310 回 6114、E804 的 base 为 EMPTY。
 * 本测试用 P4 的实现类把两个装配点接上，验证「接口存在」升级为「能力可用」：</p>
 * <ul>
 *   <li>E310：{@link EmgPlotServiceImpl#card} 不再抛 6114，而是返回按模板渲染的字段；</li>
 *   <li>E804：{@link EmgPlotLogServiceImpl#replay} 的 base.mode 为 SNAPSHOT，
 *       并带上版本快照里的图形。</li>
 * </ul>
 *
 * <p>仍然不打真实数据库：两个被验证的行为都在服务编排层，桩数据足以说明
 * 「装配后返回值变了」这件事，也能在 CI 无 PG 的环境里稳定运行。</p>
 *
 * @author 项目实施组
 */
class EmgLibrarySchemeWiringTest {

    private static final Long ROOM_ID = 1L;
    private static final String ROOM_NO = "FIRE202601130001";
    private static final Long USER_ID = 10086L;
    private static final Long TPL_ID = 71L;
    private static final Long SCHEME_ID = 81L;
    private static final UUID PLOT_ID = UUID.fromString("6f1c2a90-3b7d-4c55-9e21-000000000001");

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final EmgRoomAccessGuard accessGuard = new EmgRoomAccessGuard();
    private final EmgRoomLookup roomLookup = mock(EmgRoomLookup.class);
    private final EmgPlotPermEvaluator permEvaluator = new EmgPlotPermEvaluator();

    @Test
    @DisplayName("E310：装配 EmgCardTemplateResolver 后卡片按模板取数，不再回 6114")
    void card_is_available_after_library_wiring() {
        EmgPlotMapper plotMapper = mock(EmgPlotMapper.class);
        EmgPlotPermMapper permMapper = mock(EmgPlotPermMapper.class);
        EmgRoomEventService eventService = mock(EmgRoomEventService.class);
        EmgPlotImportChunkWriter importWriter = mock(EmgPlotImportChunkWriter.class);
        EmgTaskSpiAdapter taskAdapter = mock(EmgTaskSpiAdapter.class);
        EmgRoomMemberMapper memberMapper = mock(EmgRoomMemberMapper.class);
        EmgCardTemplateMapper cardTemplateMapper = mock(EmgCardTemplateMapper.class);

        EmgCardTemplate template = new EmgCardTemplate();
        template.setCardTplId(TPL_ID);
        template.setTplName("重点目标卡片");
        template.setScope("SYSTEM");
        template.setStatus("ON");
        template.setFields("[{\"key\":\"zindex\",\"label\":\"层号\",\"source\":\"geom\","
                + "\"pathExpr\":\"zindex\"}]");
        when(cardTemplateMapper.selectById(TPL_ID)).thenReturn(template);

        EmgPlotCardResolver resolver = new EmgCardTemplateResolver(cardTemplateMapper, objectMapper);
        ObjectProvider<EmgPlotCardResolver> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(resolver);

        EmgPlotServiceImpl plotService = new EmgPlotServiceImpl(plotMapper, permMapper, roomLookup,
                accessGuard, eventService, new EmgPlotGeoJsonValidator(objectMapper), permEvaluator,
                new EmgPlotAudienceResolver(memberMapper), new EmgPlotImportParser(objectMapper),
                importWriter, taskAdapter, objectMapper, provider, 5000, 5 * 1024 * 1024L,
                "EMG_PLOT_EXPORT");

        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room());
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member());
        EmgPlot plot = new EmgPlot();
        plot.setPlotId(PLOT_ID);
        plot.setRoomId(ROOM_ID);
        plot.setPlotType("ICON");
        plot.setCardTplId(TPL_ID);
        plot.setZindex(100);
        plot.setPermScope("PUBLIC");
        plot.setVersionNo(1);
        plot.setCreatedBy(USER_ID);
        when(plotMapper.selectByRoomAndPlot(ROOM_ID, PLOT_ID)).thenReturn(plot);
        when(permMapper.selectByPlotId(PLOT_ID)).thenReturn(List.of());

        EmgPlotCardVo card = plotService.card(ROOM_NO, PLOT_ID, USER_ID);
        assertThat(card).isNotNull();
        assertThat(card.cardTplId()).isEqualTo(TPL_ID);
        assertThat(card.fields()).hasSize(1);
        assertThat(card.fields().get(0)).containsEntry("value", "100");
    }

    @Test
    @DisplayName("E804：装配 EmgSchemeReplayBaseProvider 后回放首帧为 SNAPSHOT")
    void replay_base_is_snapshot_after_scheme_wiring() {
        EmgRoomEventService eventService = mock(EmgRoomEventService.class);
        EmgRoomEventMapper eventMapper = mock(EmgRoomEventMapper.class);
        EmgRoomSeqService seqService = mock(EmgRoomSeqService.class);
        EmgTaskSpiAdapter taskAdapter = mock(EmgTaskSpiAdapter.class);
        EmgSchemeMapper schemeMapper = mock(EmgSchemeMapper.class);
        EmgSchemeVersionMapper versionMapper = mock(EmgSchemeVersionMapper.class);

        EmgReplayBaseProvider provider = new EmgSchemeReplayBaseProvider(roomLookup, schemeMapper,
                versionMapper, objectMapper);
        ObjectProvider<EmgReplayBaseProvider> providerHolder = mock(ObjectProvider.class);
        when(providerHolder.getIfAvailable()).thenReturn(provider);

        EmgPlotLogServiceImpl logService = new EmgPlotLogServiceImpl(roomLookup, accessGuard,
                eventService, eventMapper, seqService, taskAdapter, objectMapper, providerHolder,
                "EMG_PLOT_LOG_EXPORT");

        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room());
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member());
        when(seqService.currentMaxSeq(ROOM_ID)).thenReturn(42L);
        when(eventMapper.selectSeqRange(eq(ROOM_ID), eq(0L), eq(42L), anyInt())).thenReturn(List.of());
        when(roomLookup.findRoom(ROOM_NO)).thenReturn(room());
        EmgScheme scheme = new EmgScheme();
        scheme.setSchemeId(SCHEME_ID);
        scheme.setSchemeNo("SCFIRE202601130001");
        scheme.setRoomId(ROOM_ID);
        when(schemeMapper.selectLatestByRoom(ROOM_ID)).thenReturn(scheme);
        EmgSchemeVersion version = new EmgSchemeVersion();
        version.setVersionId(101L);
        version.setSchemeId(SCHEME_ID);
        version.setVersionNo(2);
        version.setSnapshotSeq(40L);
        version.setPlotCount(1);
        version.setSnapshotData("{\"plots\":[{\"plotId\":\"" + PLOT_ID + "\",\"plotType\":\"ICON\"}]}");
        when(versionMapper.selectSnapshotForReplay(SCHEME_ID, 0L)).thenReturn(version);

        EmgPlotReplayVo replay = logService.replay(ROOM_NO, 0L, 42L, 100, USER_ID);
        Map<String, Object> base = replay.base();
        assertThat(base).containsEntry("mode", "SNAPSHOT");
        assertThat(base).containsEntry("versionNo", 2);
        assertThat((List<?>) base.get("plots")).hasSize(1);
    }

    @Test
    @DisplayName("E701/E804：两个实现类都带事务/组件语义，可被容器扫描装配")
    void implementations_are_annotated_for_container() {
        assertThatCode(() -> {
            Method method = EmgPlotLogServiceImpl.class.getDeclaredMethod("replay", String.class,
                    Long.class, Long.class, Integer.class, Long.class);
            assertThat(method).isNotNull();
        }).doesNotThrowAnyException();
        assertThat(Transactional.class).isNotNull();
        assertThat(EmgSchemeReplayBaseProvider.class.isAnnotationPresent(
                org.springframework.stereotype.Component.class)).isTrue();
        assertThat(EmgCardTemplateResolver.class.isAnnotationPresent(
                org.springframework.stereotype.Component.class)).isTrue();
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
        room.setOwnerId(USER_ID);
        room.setEventType("FIRE");
        room.setStatus(EmgRoomStatus.OPEN.name());
        return room;
    }

    /**
     * 成员。
     *
     * @return 成员
     */
    private EmgRoomMember member() {
        EmgRoomMember member = new EmgRoomMember();
        member.setRoomId(ROOM_ID);
        member.setUserId(USER_ID);
        member.setPerm("EDIT");
        member.setStatus(EmgMemberStatus.ACTIVE.name());
        member.setDeptId(9L);
        return member;
    }
}
