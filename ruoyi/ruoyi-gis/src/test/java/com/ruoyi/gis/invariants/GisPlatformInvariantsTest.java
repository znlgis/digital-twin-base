package com.ruoyi.gis.invariants;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.config.GisExceptionHandler;
import com.ruoyi.gis.config.JsonbTypeHandler;
import com.ruoyi.gis.config.UuidTypeHandler;
import com.ruoyi.gis.domain.GisFeatureSaveResult;
import com.ruoyi.gis.domain.GisLayer;
import com.ruoyi.gis.domain.GisTask;
import com.ruoyi.gis.mapper.GisLayerPermissionMapper;
import com.ruoyi.gis.permission.LayerPermissionEvaluator;
import com.ruoyi.gis.service.GisFeatureService;
import com.ruoyi.gis.service.GisLayerService;
import com.ruoyi.gis.service.GisTaskService;
import com.ruoyi.gis.spatial.impl.CrsTransformFacade;
import com.ruoyi.gis.spi.dto.FeatureBatchCmd;
import com.ruoyi.gis.spi.dto.FeatureDto;
import com.ruoyi.gis.spi.dto.FeatureQuery;
import com.ruoyi.gis.spi.dto.HighlightCommandCmd;
import com.ruoyi.gis.spi.dto.LayerPermissionQuery;
import com.ruoyi.gis.spi.dto.TaskStateVO;
import com.ruoyi.gis.spi.dto.ViewCommandCmd;
import com.ruoyi.gis.spi.exception.SpiErrorCode;
import com.ruoyi.gis.spi.exception.SpiException;
import com.ruoyi.gis.spi.impl.FeatureSpiImpl;
import com.ruoyi.gis.spi.impl.LayerSpiImpl;
import com.ruoyi.gis.spi.impl.MapCommandSpiImpl;
import com.ruoyi.gis.spi.impl.PermissionSpiImpl;
import com.ruoyi.gis.spi.impl.TaskSpiImpl;
import org.apache.ibatis.type.JdbcType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PGobject;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("GIS 平台契约层不变量（错误码/异常处理/SPI）")
class GisPlatformInvariantsTest {

    @Test
    @DisplayName("错误码：按数字反查，未知码兜底 INTERNAL_ERROR")
    void errorCodeOfFallsBackToInternal() {
        assertThat(GisErrorCode.of(1002)).isEqualTo(GisErrorCode.UNSUPPORTED_FORMAT);
        assertThat(GisErrorCode.of(2017)).isEqualTo(GisErrorCode.SEARCH_OVERFLOW);
        assertThat(GisErrorCode.of(9999)).as("未知码必须兜底，不能返回 null")
                .isEqualTo(GisErrorCode.INTERNAL_ERROR);
    }

    @Test
    @DisplayName("业务异常：detail 空白时解析出错误码自带的提示")
    void bizExceptionBlankDetailFallsBackToCodeMessage() {
        GisBizException e = new GisBizException(GisErrorCode.CHUNK_MISSING, "   ");
        assertThat(e.resolveMessage()).isEqualTo(GisErrorCode.CHUNK_MISSING.getMessage());
    }

    @Test
    @DisplayName("全局异常处理：业务码与 HTTP 状态必须透传（2020 → 409）")
    void exceptionHandlerPropagatesCodeAndStatus() {
        ResponseEntity<Map<String, Object>> response = new GisExceptionHandler()
                .handleGisBizException(new GisBizException(GisErrorCode.CHUNK_MISSING, "分片缺失"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().get("code")).isEqualTo(2020);
    }

    @Test
    @DisplayName("JSONB 类型处理器：必须以 PGobject(jsonb) 绑定，否则 PostgreSQL 拒绝")
    void jsonbTypeHandlerBindsPgObjectJsonb() throws Exception {
        PreparedStatement ps = mock(PreparedStatement.class);
        new JsonbTypeHandler().setNonNullParameter(ps, 1, "{\"a\":1}", JdbcType.OTHER);
        org.mockito.ArgumentCaptor<Object> captor = org.mockito.ArgumentCaptor.forClass(Object.class);
        verify(ps).setObject(eq(1), captor.capture());
        assertThat(captor.getValue()).isInstanceOf(PGobject.class);
        assertThat(((PGobject) captor.getValue()).getType()).isEqualTo("jsonb");
    }

    @Test
    @DisplayName("UUID 类型处理器：以 setObject 绑定 UUID（驱动按 uuid 类型发送）")
    void uuidTypeHandlerBindsObject() throws Exception {
        PreparedStatement ps = mock(PreparedStatement.class);
        UUID uuid = UUID.randomUUID();
        new UuidTypeHandler().setNonNullParameter(ps, 2, uuid, JdbcType.OTHER);
        verify(ps).setObject(2, uuid);
    }

    @Test
    @DisplayName("SPI-02：单次批量超过 1000 条必须拒绝")
    void featureSpiRejectsOversizeBatch() {
        List<FeatureDto> features = new ArrayList<>();
        for (int i = 0; i < 1001; i++) {
            features.add(new FeatureDto("f" + i, "POINT (113 23)", Map.of()));
        }
        FeatureSpiImpl spi = new FeatureSpiImpl(mock(GisFeatureService.class), mock(CrsTransformFacade.class));
        assertThatThrownBy(() -> spi.batchSave(new FeatureBatchCmd(1L, 4490, features)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("SPI-02：分页 pageSize 上限 500")
    void featureSpiRejectsOversizePage() {
        GisFeatureService service = mock(GisFeatureService.class);
        when(service.page(anyLong(), anyInt(), anyInt())).thenReturn(List.of());
        when(service.count(anyLong())).thenReturn(0L);
        FeatureSpiImpl spi = new FeatureSpiImpl(service, mock(CrsTransformFacade.class));
        assertThatThrownBy(() -> spi.page(new FeatureQuery(1L, 1, 600, null, null, Map.of())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("SPI-09：任务状态透传 errorCode 字符串")
    void taskSpiPassesErrorCode() {
        GisTaskService service = mock(GisTaskService.class);
        GisTask task = new GisTask();
        task.setTaskId(9L);
        task.setTaskType("MVT_PUBLISH");
        task.setStatus("FAILED");
        task.setProgress(100);
        task.setErrorCode(2014);
        when(service.getById(9L)).thenReturn(task);
        TaskStateVO state = new TaskSpiImpl(service).state(9L);
        assertThat(state.getErrorCode()).isEqualTo("2014");
    }

    @Test
    @DisplayName("SPI-09：GisBizException 映射为契约层 SpiException（保留语义错误码）")
    void spiExceptionMapperKeepsSemanticCode() {
        GisTaskService service = mock(GisTaskService.class);
        when(service.getById(7L)).thenThrow(new GisBizException(GisErrorCode.LAYER_NOT_FOUND, "x"));
        assertThatThrownBy(() -> new TaskSpiImpl(service).state(7L))
                .isInstanceOf(SpiException.class)
                .satisfies(e -> assertThat(((SpiException) e).getErrorCode())
                        .isEqualTo(SpiErrorCode.LAYER_NOT_FOUND));
    }

    @Test
    @DisplayName("SPI-01：setVisible(true) 落库状态 0，false 落库状态 1")
    void layerSpiMapsVisibleToStatus() {
        GisLayerService service = mock(GisLayerService.class);
        when(service.updateLayerStatus(anyLong(), any())).thenReturn(1);
        LayerSpiImpl spi = new LayerSpiImpl(service);
        assertThat(spi.setVisible(5L, true)).isTrue();
        verify(service).updateLayerStatus(5L, "0");
    }

    @Test
    @DisplayName("SPI-11：地图指令信封版本固定为 1")
    void mapCommandEnvelopeVersionIsFrozen() {
        var command = new MapCommandSpiImpl().viewCommand(
                new ViewCommandCmd(113.0, 23.0, 4490, 12.0, "basemap"));
        assertThat(command.getV()).isEqualTo(1);
        assertThat(command.getType()).isEqualTo("map.view.locate");
    }

    @Test
    @DisplayName("SPI-11：高亮时长缺省 3000ms")
    void mapCommandHighlightDefaultDuration() {
        var command = new MapCommandSpiImpl().highlightCommand(
                new HighlightCommandCmd(1L, "uuid-1", null));
        assertThat(command.getPayload().get("durationMs")).isEqualTo(3000);
    }

    @Test
    @DisplayName("SPI-10：停用（status=1）的公开图层不得因 isPublic=1 被放行")
    void permissionSpiRequiresLayerEnabled() {
        GisLayerService layerService = mock(GisLayerService.class);
        GisLayer layer = new GisLayer();
        layer.setLayerId(3L);
        layer.setIsPublic("1");
        layer.setStatus("1");
        when(layerService.selectLayerById(3L)).thenReturn(layer);

        LayerPermissionEvaluator evaluator = mock(LayerPermissionEvaluator.class);
        when(evaluator.evaluate(any(), any(), any(), any(), anyBoolean())).thenReturn(null);
        when(evaluator.meets(null, "READ")).thenReturn(false);

        PermissionSpiImpl spi = new PermissionSpiImpl(layerService, evaluator,
                mock(GisLayerPermissionMapper.class));
        assertThat(spi.canRead(1L, 3L)).isFalse();
        assertThat(spi.filterLayerIds(new LayerPermissionQuery(1L, 1L, List.of(3L)))).isEmpty();
    }
}