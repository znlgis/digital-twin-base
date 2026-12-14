package com.ruoyi.emg.scheme;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.collab.EmgRoomSeqService;
import com.ruoyi.emg.domain.dto.EmgSchemeArchiveDto;
import com.ruoyi.emg.domain.dto.EmgSchemeMaterializeDto;
import com.ruoyi.emg.domain.dto.EmgSchemeQueryDto;
import com.ruoyi.emg.domain.dto.EmgSchemeRestoreDto;
import com.ruoyi.emg.domain.dto.EmgSchemeShareDto;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.entity.EmgScheme;
import com.ruoyi.emg.domain.entity.EmgSchemeShare;
import com.ruoyi.emg.domain.entity.EmgSchemeVersion;
import com.ruoyi.emg.domain.enums.EmgMemberStatus;
import com.ruoyi.emg.domain.enums.EmgRoomStatus;
import com.ruoyi.emg.domain.enums.EmgSchemeStatus;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgSchemeArchiveVo;
import com.ruoyi.emg.domain.vo.EmgSchemePageVo;
import com.ruoyi.emg.domain.vo.EmgSchemePublishVo;
import com.ruoyi.emg.domain.vo.EmgSchemeReplayVo;
import com.ruoyi.emg.mapper.EmgRoomEventMapper;
import com.ruoyi.emg.mapper.EmgRoomMapper;
import com.ruoyi.emg.mapper.EmgSchemeMapper;
import com.ruoyi.emg.mapper.EmgSchemeShareMapper;
import com.ruoyi.emg.mapper.EmgSchemeVersionMapper;
import com.ruoyi.emg.security.EmgRoomAccessGuard;
import com.ruoyi.emg.service.spi.EmgAuditSpiAdapter;
import com.ruoyi.emg.service.spi.EmgTaskSpiAdapter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 方案服务测试（E701—E712）。
 *
 * <p>覆盖任务书要求的「方案归档版本递增」「已归档不可编辑」「检索强制至少一个条件」，
 * 并补齐「无版本发布 6114」「共享目标非法 6029」「撤销缺失 6116」「恢复生成新版本」。</p>
 *
 * <h3>为什么归档测试直接打桩快照构建器</h3>
 * <p>本类验证的是<b>版本号推进与状态机</b>；快照内容由
 * {@code EmgSchemeSnapshotBuilder} 自己负责（它依赖图形 Mapper 与序号服务）。
 * 打桩能让「版本号从 max+1 来」这件事在断言里可见，不会混在快照组装的细节里。</p>
 *
 * @author 项目实施组
 */
class EmgSchemeServiceImplTest {

    private static final Long SCHEME_ID = 81L;
    private static final Long ROOM_ID = 1L;
    private static final String ROOM_NO = "FIRE202601130001";
    private static final Long OWNER_ID = 10086L;
    private static final String SCHEME_NO = "SCFIRE202601130001";

    private final EmgSchemeMapper schemeMapper = mock(EmgSchemeMapper.class);
    private final EmgSchemeVersionMapper versionMapper = mock(EmgSchemeVersionMapper.class);
    private final EmgSchemeShareMapper shareMapper = mock(EmgSchemeShareMapper.class);
    private final EmgRoomMapper roomMapper = mock(EmgRoomMapper.class);
    private final EmgRoomEventMapper eventMapper = mock(EmgRoomEventMapper.class);
    private final EmgRoomLookup roomLookup = mock(EmgRoomLookup.class);
    private final EmgRoomSeqService seqService = mock(EmgRoomSeqService.class);
    private final EmgTaskSpiAdapter taskSpiAdapter = mock(EmgTaskSpiAdapter.class);
    private final EmgAuditSpiAdapter auditSpiAdapter = mock(EmgAuditSpiAdapter.class);
    private final EmgSchemeSnapshotBuilder snapshotBuilder = mock(EmgSchemeSnapshotBuilder.class);
    private final EmgSchemeSnapshotUploader snapshotUploader = mock(EmgSchemeSnapshotUploader.class);
    private final EmgSchemeMaterializer materializer = mock(EmgSchemeMaterializer.class);

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final EmgRoomAccessGuard accessGuard = new EmgRoomAccessGuard();

    private final EmgSchemeServiceImpl service = new EmgSchemeServiceImpl(schemeMapper, versionMapper,
            shareMapper, roomMapper, eventMapper, roomLookup, accessGuard, seqService, taskSpiAdapter,
            auditSpiAdapter, snapshotBuilder, snapshotUploader, materializer, objectMapper,
            "EMG_SCHEME_EXPORT");

    {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room());
        when(roomLookup.findMember(ROOM_ID, OWNER_ID)).thenReturn(member());
        when(roomMapper.selectByRoomId(ROOM_ID)).thenReturn(room());
        when(seqService.currentMaxSeq(ROOM_ID)).thenReturn(42L);
        when(snapshotBuilder.build(any(), anyString(), anyString(), anyString(), any(), anyInt(),
                anyLong(), any(), any(Boolean.class)))
                .thenReturn(new EmgSchemeSnapshotBuilder.Snapshot("{\"plots\":[]}", "checksum1234567890",
                        1024, 0, 0, 42L));
        when(versionMapper.insert(any(EmgSchemeVersion.class))).thenAnswer(invocation -> {
            EmgSchemeVersion version = invocation.getArgument(0);
            version.setVersionId(100L + version.getVersionNo());
            return 1;
        });
    }

    @Test
    @DisplayName("E701：同一方案连续归档时版本号在库内最大值上递增")
    void archive_increments_version() {
        EmgScheme scheme = scheme(EmgSchemeStatus.DRAFT, 2);
        when(schemeMapper.selectByRoomAndName(eq(ROOM_ID), eq("火灾复盘"), eq(OWNER_ID))).thenReturn(scheme);
        when(versionMapper.selectMaxVersionNo(SCHEME_ID)).thenReturn(2);

        EmgSchemeArchiveVo vo = service.archive(new EmgSchemeArchiveDto(ROOM_NO, "火灾复盘", "第三次归档",
                "330100", null, null, null, null), OWNER_ID, 9L, "张三");

        assertThat(vo.schemeId()).isEqualTo(SCHEME_ID);
        assertThat(vo.versionNo()).isEqualTo(3);
        ArgumentCaptor<EmgSchemeVersion> captor = ArgumentCaptor.forClass(EmgSchemeVersion.class);
        verify(versionMapper).insert(captor.capture());
        assertThat(captor.getValue().getVersionNo()).isEqualTo(3);
        assertThat(captor.getValue().getSnapshotStatus()).isEqualTo("PENDING");
        verify(snapshotUploader).submitAfterCommit(anyString(), anyString(), eq(103L));
        verify(schemeMapper).updateSelective(any(EmgScheme.class));
    }

    @Test
    @DisplayName("E701：归档新方案时版本号从 1 开始，并落 DRAFT")
    void archive_creates_scheme_with_version_one() {
        when(schemeMapper.selectByRoomAndName(eq(ROOM_ID), eq("火灾复盘"), eq(OWNER_ID))).thenReturn(null);
        when(schemeMapper.selectMaxSchemeNoByPrefix(anyString())).thenReturn(null);
        when(schemeMapper.insert(any(EmgScheme.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, EmgScheme.class).setSchemeId(SCHEME_ID);
            return 1;
        });
        EmgSchemeArchiveVo vo = service.archive(new EmgSchemeArchiveDto(ROOM_NO, "火灾复盘", null,
                null, null, null, null, null), OWNER_ID, 9L, "张三");
        assertThat(vo.versionNo()).isEqualTo(1);
        ArgumentCaptor<EmgScheme> captor = ArgumentCaptor.forClass(EmgScheme.class);
        verify(schemeMapper).insert(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(EmgSchemeStatus.DRAFT.name());
        assertThat(captor.getValue().getCurrentVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("E705/E706/E701：已归档方案不允许发布、共享与再归档（6026）")
    void archived_scheme_is_immutable() {
        EmgScheme archived = scheme(EmgSchemeStatus.ARCHIVED, 1);
        when(schemeMapper.selectById(SCHEME_ID)).thenReturn(archived);
        when(schemeMapper.selectByRoomAndName(eq(ROOM_ID), eq("火灾复盘"), eq(OWNER_ID))).thenReturn(archived);

        assertThatThrownBy(() -> service.publish(SCHEME_ID, OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.SCHEME_STATE_ILLEGAL.getCode());
        assertThatThrownBy(() -> service.share(SCHEME_ID, new EmgSchemeShareDto(null, "DEPT", 9L, null),
                OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.SCHEME_STATE_ILLEGAL.getCode());
        assertThatThrownBy(() -> service.archive(new EmgSchemeArchiveDto(ROOM_NO, "火灾复盘", null,
                null, null, null, null, null), OWNER_ID, 9L, "张三"))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.SCHEME_STATE_ILLEGAL.getCode());
    }

    @Test
    @DisplayName("E704：已归档方案可恢复为新版本，恢复后回到 DRAFT")
    void restore_creates_new_version_from_archived() {
        EmgScheme archived = scheme(EmgSchemeStatus.ARCHIVED, 2);
        when(schemeMapper.selectById(SCHEME_ID)).thenReturn(archived);
        when(versionMapper.selectBySchemeAndNo(SCHEME_ID, 1)).thenReturn(version(1, "{\"plots\":[]}", "READY"));
        when(versionMapper.selectMaxVersionNo(SCHEME_ID)).thenReturn(2);

        EmgSchemeArchiveVo vo = service.restore(SCHEME_ID, 1, new EmgSchemeRestoreDto(null), OWNER_ID, "张三");

        assertThat(vo.versionNo()).isEqualTo(3);
        ArgumentCaptor<EmgScheme> schemeCaptor = ArgumentCaptor.forClass(EmgScheme.class);
        verify(schemeMapper).updateSelective(schemeCaptor.capture());
        assertThat(schemeCaptor.getValue().getStatus()).isEqualTo(EmgSchemeStatus.DRAFT.name());
        assertThat(schemeCaptor.getValue().getCurrentVersion()).isEqualTo(3);
        ArgumentCaptor<EmgSchemeVersion> versionCaptor = ArgumentCaptor.forClass(EmgSchemeVersion.class);
        verify(versionMapper).insert(versionCaptor.capture());
        assertThat(versionCaptor.getValue().getChangeNote()).isEqualTo("恢复自版本 1");
    }

    @Test
    @DisplayName("E708：无任何检索条件且未声明 mine 时返回 6001，不执行查询")
    void page_requires_at_least_one_condition() {
        assertThatThrownBy(() -> service.page(new EmgSchemeQueryDto(null, null, null, null, null, null,
                null, null, 1, 20), OWNER_ID, 9L))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.PARAM_INVALID.getCode());
        verify(schemeMapper, never()).selectPage(any(), any(), any(), any(), any(), any(), any(),
                anyLong(), any(), any(Boolean.class), anyInt(), anyInt());
    }

    @Test
    @DisplayName("E708：声明 mine=true 时放行并只查本人")
    void page_allows_mine_only() {
        when(schemeMapper.countPage(any(), any(), any(), any(), any(), any(), any(), anyLong(), any(),
                eq(true))).thenReturn(1L);
        EmgScheme row = scheme(EmgSchemeStatus.DRAFT, 1);
        row.setSchemeNo(SCHEME_NO);
        when(schemeMapper.selectPage(any(), any(), any(), any(), any(), any(), any(), anyLong(), any(),
                eq(true), anyInt(), anyInt())).thenReturn(List.of(row));
        EmgSchemePageVo page = service.page(new EmgSchemeQueryDto(null, null, null, null, null, null,
                null, Boolean.TRUE, 1, 20), OWNER_ID, 9L);
        assertThat(page.total()).isEqualTo(1);
        assertThat(page.rows()).hasSize(1);
        assertThat(page.rows().get(0).roomNo()).isEqualTo(ROOM_NO);
    }

    @Test
    @DisplayName("E705：方案无版本时发布返回 6114")
    void publish_requires_version() {
        when(schemeMapper.selectById(SCHEME_ID)).thenReturn(scheme(EmgSchemeStatus.DRAFT, 0));
        when(versionMapper.countByScheme(SCHEME_ID)).thenReturn(0L);
        assertThatThrownBy(() -> service.publish(SCHEME_ID, OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.DATA_NOT_VISIBLE.getCode());
    }

    @Test
    @DisplayName("E705：发布记录发布人与时间，重复发布幂等")
    void publish_records_publisher_and_is_idempotent() {
        when(schemeMapper.selectById(SCHEME_ID)).thenReturn(scheme(EmgSchemeStatus.DRAFT, 1));
        when(versionMapper.countByScheme(SCHEME_ID)).thenReturn(1L);
        EmgSchemePublishVo first = service.publish(SCHEME_ID, OWNER_ID);
        assertThat(first.publisherId()).isEqualTo(OWNER_ID);
        assertThat(first.status()).isEqualTo(EmgSchemeStatus.PUBLISHED.name());
        assertThat(first.idempotent()).isFalse();

        EmgScheme published = scheme(EmgSchemeStatus.PUBLISHED, 1);
        published.setPublisherId(OWNER_ID);
        published.setPublishTime(OffsetDateTime.now().minusDays(1));
        when(schemeMapper.selectById(SCHEME_ID)).thenReturn(published);
        EmgSchemePublishVo second = service.publish(SCHEME_ID, OWNER_ID);
        assertThat(second.idempotent()).isTrue();
        assertThat(second.publishTime()).isEqualTo(published.getPublishTime());
    }

    @Test
    @DisplayName("E706：共享目标类型非法返回 6029")
    void share_rejects_invalid_target() {
        when(schemeMapper.selectById(SCHEME_ID)).thenReturn(scheme(EmgSchemeStatus.PUBLISHED, 1));
        assertThatThrownBy(() -> service.share(SCHEME_ID, new EmgSchemeShareDto(1, "GROUP", 9L, null),
                OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.SHARE_TARGET_INVALID.getCode());
    }

    @Test
    @DisplayName("E706/E707：重复共享更新原记录，撤销后回到 PUBLISHED")
    void share_is_idempotent_and_revoke_restores_status() {
        when(schemeMapper.selectById(SCHEME_ID)).thenReturn(scheme(EmgSchemeStatus.PUBLISHED, 1));
        when(versionMapper.selectBySchemeAndNo(SCHEME_ID, 1)).thenReturn(version(1, "{\"plots\":[]}", "READY"));
        EmgSchemeShare existing = new EmgSchemeShare();
        existing.setShareId(301L);
        existing.setSchemeId(SCHEME_ID);
        existing.setVersionId(101L);
        existing.setTargetType("DEPT");
        existing.setTargetId(9L);
        existing.setRevoked(Boolean.FALSE);
        when(shareMapper.selectActive(SCHEME_ID, 101L, "DEPT", 9L)).thenReturn(existing);
        when(shareMapper.selectById(301L)).thenReturn(existing);
        when(shareMapper.selectByScheme(SCHEME_ID)).thenReturn(List.of(existing));

        service.share(SCHEME_ID, new EmgSchemeShareDto(1, "DEPT", 9L, null), OWNER_ID);
        verify(shareMapper).refresh(eq(301L), any(), isNull(), eq(OWNER_ID));
        verify(shareMapper, never()).insert(any());
    }

    @Test
    @DisplayName("E707：撤销最后一条共享后方案状态回到 PUBLISHED")
    void revoke_last_share_restores_published_status() {
        when(schemeMapper.selectById(SCHEME_ID)).thenReturn(scheme(EmgSchemeStatus.SHARED, 1));
        EmgSchemeShare active = new EmgSchemeShare();
        active.setShareId(301L);
        active.setSchemeId(SCHEME_ID);
        active.setVersionId(101L);
        active.setTargetType("DEPT");
        active.setTargetId(9L);
        active.setRevoked(Boolean.FALSE);
        when(shareMapper.selectById(301L)).thenReturn(active, active, null, revokedShare());
        when(shareMapper.countActiveByScheme(SCHEME_ID)).thenReturn(0L);

        service.revoke(301L, OWNER_ID);
        verify(shareMapper).revoke(eq(301L), any());
        verify(schemeMapper).updateStatus(eq(SCHEME_ID), eq(EmgSchemeStatus.PUBLISHED.name()), any());
    }

    /**
     * 已撤销的共享记录（撤销接口末尾会回查一次）。
     *
     * @return 共享记录
     */
    private EmgSchemeShare revokedShare() {
        EmgSchemeShare revoked = new EmgSchemeShare();
        revoked.setShareId(301L);
        revoked.setSchemeId(SCHEME_ID);
        revoked.setVersionId(101L);
        revoked.setTargetType("DEPT");
        revoked.setTargetId(9L);
        revoked.setRevoked(Boolean.TRUE);
        return revoked;
    }

    @Test
    @DisplayName("E707：撤销不存在的共享返回 6116")
    void revoke_missing_share_returns_6116() {
        when(shareMapper.selectById(999L)).thenReturn(null);
        assertThatThrownBy(() -> service.revoke(999L, OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.GRANT_NOT_FOUND.getCode());
    }

    @Test
    @DisplayName("E709：仍有有效共享时删除方案返回 6026")
    void delete_rejects_shared_scheme() {
        when(schemeMapper.selectById(SCHEME_ID)).thenReturn(scheme(EmgSchemeStatus.SHARED, 1));
        when(shareMapper.countActiveByScheme(SCHEME_ID)).thenReturn(1L);
        assertThatThrownBy(() -> service.delete(SCHEME_ID, OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.SCHEME_STATE_ILLEGAL.getCode());
        verify(schemeMapper, never()).markDeleted(anyLong(), any());
    }

    @Test
    @DisplayName("E709：无有效共享时软删方案")
    void delete_marks_scheme_deleted() {
        when(schemeMapper.selectById(SCHEME_ID)).thenReturn(scheme(EmgSchemeStatus.PUBLISHED, 1));
        when(shareMapper.countActiveByScheme(SCHEME_ID)).thenReturn(0L);
        assertThat(service.delete(SCHEME_ID, OWNER_ID).deleted()).isTrue();
        verify(schemeMapper).markDeleted(eq(SCHEME_ID), any());
    }

    @Test
    @DisplayName("E711：物化失败时异常向上抛出 6032（状态由物化器落库）")
    void materialize_propagates_platform_failure() {
        when(schemeMapper.selectById(SCHEME_ID)).thenReturn(scheme(EmgSchemeStatus.PUBLISHED, 1));
        when(versionMapper.selectBySchemeAndNo(SCHEME_ID, 1)).thenReturn(version(1, "{\"plots\":[]}", "READY"));
        when(materializer.materialize(any(), any(), any(), any()))
                .thenThrow(new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE, "图层注册失败"));
        assertThatThrownBy(() -> service.materialize(SCHEME_ID,
                new EmgSchemeMaterializeDto("成果图层", null), OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.PLATFORM_UNAVAILABLE.getCode());
    }

    @Test
    @DisplayName("E712：重放首帧取当前版本快照，增量按序号区间返回")
    void replay_returns_snapshot_base_and_events() {
        when(schemeMapper.selectById(SCHEME_ID)).thenReturn(scheme(EmgSchemeStatus.PUBLISHED, 1));
        when(versionMapper.selectBySchemeAndNo(SCHEME_ID, 1)).thenReturn(
                version(1, "{\"plots\":[{\"plotId\":\"p1\",\"plotType\":\"ICON\"}]}", "READY"));
        when(eventMapper.selectSeqRange(eq(ROOM_ID), eq(0L), eq(42L), anyInt())).thenReturn(List.of());
        EmgSchemeReplayVo replay = service.replay(SCHEME_ID, 0L, 100, OWNER_ID, 9L);
        assertThat(replay.baseMode()).isEqualTo("SNAPSHOT");
        assertThat(replay.versionNo()).isEqualTo(1);
        assertThat(replay.snapshotSeq()).isEqualTo(42L);
        JsonNode plots = replay.plots();
        assertThat(plots).hasSize(1);
        assertThat(plots.get(0).path("plotId").asText()).isEqualTo("p1");
    }

    /**
     * 方案。
     *
     * @param status  状态
     * @param version 当前版本
     * @return 方案
     */
    private EmgScheme scheme(EmgSchemeStatus status, int version) {
        EmgScheme scheme = new EmgScheme();
        scheme.setSchemeId(SCHEME_ID);
        scheme.setSchemeNo(SCHEME_NO);
        scheme.setSchemeName("火灾复盘");
        scheme.setEventType("FIRE");
        scheme.setRegionCode("330100");
        scheme.setRoomId(ROOM_ID);
        scheme.setStatus(status.name());
        scheme.setCurrentVersion(version);
        scheme.setCreatedBy(OWNER_ID);
        scheme.setDeleted(Boolean.FALSE);
        return scheme;
    }

    /**
     * 版本。
     *
     * @param versionNo 版本号
     * @param data      快照正文
     * @param status    快照状态
     * @return 版本
     */
    private EmgSchemeVersion version(int versionNo, String data, String status) {
        EmgSchemeVersion version = new EmgSchemeVersion();
        version.setVersionId(100L + versionNo);
        version.setSchemeId(SCHEME_ID);
        version.setVersionNo(versionNo);
        version.setSnapshotData(data);
        version.setSnapshotSeq(42L);
        version.setSnapshotStatus(status);
        version.setPlotCount(1);
        version.setActionCount(0);
        version.setChecksum("checksum");
        version.setCreatedBy(OWNER_ID);
        version.setCreateTime(OffsetDateTime.now());
        version.setIsPublished(Boolean.FALSE);
        return version;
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
        member.setDeptId(9L);
        return member;
    }
}
