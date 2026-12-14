package com.ruoyi.gis.service;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisLayer;
import com.ruoyi.gis.domain.GisLayerPublish;
import com.ruoyi.gis.domain.GisTask;
import com.ruoyi.gis.mapper.GisLayerMapper;
import com.ruoyi.gis.mapper.GisLayerPublishMapper;
import com.ruoyi.gis.task.TaskType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 服务发布（API-110 / API-111）。
 *
 * <p>依据：详细设计 §6.5。**发布不是同步动作**：切瓦片要跑几十秒到几分钟，
 * 因此 API-110 只做两件事——校验前置条件、提交一个 MVT_PUBLISH 任务，
 * 返回 taskId 供前端轮询。真正的发布记录由 {@code MvtPublishHandler} 在任务里写。</p>
 *
 * <p>这一点必须说清楚：如果 API-110 同步生成一条"已发布"记录再异步切瓦片，
 * 前端会立刻看到一个还不存在的服务地址——假成功比失败更难排查。</p>
 *
 * @author 项目实施组
 */
@Service
public class GisLayerPublishService {

    private static final Logger log = LoggerFactory.getLogger(GisLayerPublishService.class);

    private final GisLayerMapper layerMapper;
    private final GisLayerPublishMapper publishMapper;
    private final GisTaskService taskService;

    public GisLayerPublishService(GisLayerMapper layerMapper,
                                  GisLayerPublishMapper publishMapper,
                                  GisTaskService taskService) {
        this.layerMapper = layerMapper;
        this.publishMapper = publishMapper;
        this.taskService = taskService;
    }

    /**
     * 发布图层：提交 MVT 发布任务。
     *
     * @param layerId  图层 ID
     * @param operator 操作人
     * @return 任务 ID 与服务类型
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> publish(Long layerId, String operator) {
        GisLayer layer = layerMapper.selectLayerById(layerId);
        if (layer == null) {
            throw new GisBizException(GisErrorCode.LAYER_NOT_FOUND, "图层不存在或已停用：" + layerId);
        }
        if (layer.getTableName() == null || layer.getTableName().isBlank()) {
            throw new GisBizException(GisErrorCode.LAYER_NOT_FOUND,
                    "图层尚未关联物理表，请先完成数据导入");
        }
        if (!"0".equals(layer.getStatus())) {
            throw new GisBizException(GisErrorCode.TASK_STATE_ILLEGAL,
                    "图层已停用，启用后才能发布");
        }

        GisTask task = new GisTask();
        task.setTaskType(TaskType.MVT_PUBLISH.name());
        task.setLayerId(layerId);
        task.setAssetId(layer.getAssetId());
        task.setParamsJson("{\"layerId\":" + layerId + "}");
        Long taskId = taskService.create(task);
        log.info("图层 {} 已提交发布任务 {}", layer.getLayerCode(), taskId);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("taskId", taskId);
        out.put("layerId", layerId);
        out.put("serviceType", "MVT");
        out.put("message", "发布任务已提交，请轮询任务状态");
        return out;
    }

    /**
     * 查询发布记录（API-111）。
     *
     * @param layerId 图层 ID
     * @return 发布记录列表，无记录返回空集合
     */
    @DataSource(DataSourceType.SLAVE)
    public List<GisLayerPublish> records(Long layerId) {
        List<GisLayerPublish> rows = publishMapper.selectByLayerId(layerId);
        return rows == null ? Collections.emptyList() : rows;
    }
}
