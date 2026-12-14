package com.ruoyi.gis.invariants;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisTask;
import com.ruoyi.gis.mapper.GisLayerMapper;
import com.ruoyi.gis.mapper.GisLayerPermissionMapper;
import com.ruoyi.gis.mapper.GisTaskLogMapper;
import com.ruoyi.gis.mapper.GisTaskMapper;
import com.ruoyi.gis.permission.LayerPermissionEvaluator;
import com.ruoyi.gis.service.GisLayerService;
import com.ruoyi.gis.service.LayerRegistrationService;
import com.ruoyi.gis.spatial.model.FieldDef;
import com.ruoyi.gis.spatial.model.FieldType;
import com.ruoyi.gis.spatial.model.GeometryType;
import com.ruoyi.gis.task.TaskCanceledException;
import com.ruoyi.gis.task.TaskContext;
import com.ruoyi.gis.task.TaskStatus;
import com.ruoyi.gis.task.TaskTimeoutException;
import com.ruoyi.gis.task.TaskType;
import com.ruoyi.gis.task.WorkerRoleCondition;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("GIS 服务层与任务状态机不变量")
class GisServiceTaskInvariantsTest {

    /* ------------------------------------------------ 图层注册与物化 DDL */

    @Test
    @DisplayName("物理表名：必须以 lyr_ 前缀 + 日期后缀（动态建表约定）")
    void tableNameHasLyrPrefixAndDate() {
        String table = new LayerRegistrationService().generateTableName("展示", "POI 点位");
        assertThat(table).startsWith("lyr_");
        assertThat(table).matches("[a-z0-9_]+");
        assertThat(table).endsWith(java.time.LocalDate.now()
                .format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE));
        assertThat(table.length()).isLessThanOrEqualTo(63);
    }

    @Test
    @DisplayName("标识符归一化：数字开头自动补 f_ 前缀（PostgreSQL 列名不能数字开头）")
    void normalizePrefixesDigitStart() {
        assertThat(new LayerRegistrationService().normalize("123abc")).isEqualTo("f_123abc");
    }

    @Test
    @DisplayName("标识符归一化：超长名截断到 40 字符")
    void normalizeTruncatesLongName() {
        assertThat(new LayerRegistrationService().normalize("a".repeat(60))).hasSize(40);
    }

    @Test
    @DisplayName("物化 DDL：INTEGER 字段落为 integer 列")
    void renderDdlUsesIntegerForIntegerField() {
        List<String> ddl = new LayerRegistrationService().renderDdl(
                "lyr_demo_poi_20261214", GeometryType.POINT, 4490,
                List.of(new FieldDef("level", FieldType.INTEGER)), "tpl");
        assertThat(ddl.get(0)).contains("level integer");
    }

    @Test
    @DisplayName("物化 DDL：几何列必须建 GiST 索引（空间查询性能底线）")
    void renderDdlCreatesGistIndex() {
        List<String> ddl = new LayerRegistrationService().renderDdl(
                "lyr_demo_poi_20261214", GeometryType.POINT, 4490, List.of(), "tpl");
        assertThat(ddl.get(1)).contains("USING gist (geom)");
    }

    @Test
    @DisplayName("物化 DDL：注释里的单引号必须转义（否则 COMMENT 语句语法错）")
    void renderDdlEscapesQuoteInComment() {
        List<String> ddl = new LayerRegistrationService().renderDdl(
                "lyr_demo_poi_20261214", GeometryType.POINT, 4490, List.of(), "O'Reilly");
        assertThat(ddl.get(2)).contains("O''Reilly");
    }

    @Test
    @DisplayName("标识符白名单：非法标识符必须 1001 拒绝")
    void assertIdentifierRejectsIllegalName() {
        LayerRegistrationService service = new LayerRegistrationService();
        service.assertIdentifier("lyr_ok_1");
        assertThatThrownBy(() -> service.assertIdentifier("Bad-Name"))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_INVALID));
    }

    /* ------------------------------------------------ 图层状态枚举 */

    @Test
    @DisplayName("图层状态：只接受 0（正常）/ 1（停用），其它值 1009")
    void layerStatusRejectsUnknownEnum() {
        GisLayerMapper mapper = mock(GisLayerMapper.class);
        LayerPermissionEvaluator evaluator = new LayerPermissionEvaluator(
                mock(GisLayerPermissionMapper.class));
        GisLayerService service = new GisLayerService(mapper, evaluator);
        assertThatThrownBy(() -> service.updateLayerStatus(1L, "2"))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.ENUM_INVALID));
    }

    /* ------------------------------------------------ 任务状态机 */

    @Test
    @DisplayName("任务状态：SUCCESS/FAILED/CANCELED 都算终态")
    void taskStatusTerminalSet() {
        assertThat(TaskStatus.SUCCESS.isTerminal()).isTrue();
        assertThat(TaskStatus.FAILED.isTerminal()).isTrue();
        assertThat(TaskStatus.CANCELED.isTerminal()).isTrue();
        assertThat(TaskStatus.PENDING.isTerminal()).isFalse();
        assertThat(TaskStatus.RUNNING.isTerminal()).isFalse();
        assertThat(TaskStatus.isTerminal(TaskStatus.FAILED)).isTrue();
        assertThat(TaskStatus.isTerminal(TaskStatus.PENDING)).isFalse();
        assertThat(TaskStatus.isTerminal(null)).isFalse();
    }

    @Test
    @DisplayName("任务状态：FAILED 与 CANCELED 都可重试")
    void taskStatusRetryableSet() {
        assertThat(TaskStatus.FAILED.isRetryable()).isTrue();
        assertThat(TaskStatus.CANCELED.isRetryable()).isTrue();
        assertThat(TaskStatus.SUCCESS.isRetryable()).isFalse();
    }

    @Test
    @DisplayName("任务类型配额：MVT 发布并发 2、超时 30 分钟、内存 512MB")
    void taskTypeLimitsAreFrozen() {
        assertThat(TaskType.MVT_PUBLISH.getConcurrency()).isEqualTo(2);
        assertThat(TaskType.MVT_PUBLISH.getTimeoutMinutes()).isEqualTo(30);
        assertThat(TaskType.MVT_PUBLISH.getMemoryMb()).isEqualTo(512);
    }

    @Test
    @DisplayName("任务进度：同一步长内不重复上报（避免刷库）")
    void taskProgressThrottlesReports() {
        GisTaskMapper mapper = mock(GisTaskMapper.class);
        TaskContext context = context(mapper, TaskType.MVT_PUBLISH);
        context.progress(0, "parse");
        context.progress(1, "parse");
        verify(mapper, times(1)).updateProgress(eq(1L), anyInt(), anyString());
    }

    @Test
    @DisplayName("任务进度：百分比钳制在 0—100")
    void taskProgressClampsPercent() {
        GisTaskMapper mapper = mock(GisTaskMapper.class);
        TaskContext context = context(mapper, TaskType.MVT_PUBLISH);
        context.progress(150, "parse");
        assertThat(context.getProgress()).isEqualTo(100);
    }

    @Test
    @DisplayName("任务检查点：取消标记为 1 时抛取消异常")
    void taskCheckpointHonorsCancelFlag() {
        GisTaskMapper mapper = mock(GisTaskMapper.class);
        when(mapper.selectCancelFlag(any())).thenReturn("1");
        TaskContext context = context(mapper, TaskType.MVT_PUBLISH);
        assertThatThrownBy(() -> context.checkpoint("parse"))
                .isInstanceOf(TaskCanceledException.class);
    }

    @Test
    @DisplayName("任务检查点：超过类型超时时间抛超时异常")
    void taskCheckpointHonorsTimeout() throws Exception {
        GisTaskMapper mapper = mock(GisTaskMapper.class);
        when(mapper.selectCancelFlag(any())).thenReturn("0");
        TaskContext context = context(mapper, TaskType.MVT_PUBLISH);
        Field field = TaskContext.class.getDeclaredField("startAt");
        field.setAccessible(true);
        field.set(context, Instant.now().minus(2, ChronoUnit.HOURS));
        assertThatThrownBy(() -> context.checkpoint("parse"))
                .isInstanceOf(TaskTimeoutException.class);
    }

    @Test
    @DisplayName("任务派发器角色条件：gis.role=worker 才启用")
    void workerRoleConditionMatchesWorker() {
        ConditionContext context = mock(ConditionContext.class);
        Environment environment = mock(Environment.class);
        when(context.getEnvironment()).thenReturn(environment);
        when(environment.getProperty("gis.role", "app")).thenReturn("worker");
        assertThat(new WorkerRoleCondition().matches(context, null)).isTrue();
    }

    private static TaskContext context(GisTaskMapper mapper, TaskType type) {
        GisTask task = new GisTask();
        task.setTaskId(1L);
        task.setTaskType(type.name());
        return new TaskContext(1L, type, "{}", Path.of("target", "invariants-tmp"),
                mapper, mock(GisTaskLogMapper.class));
    }
}