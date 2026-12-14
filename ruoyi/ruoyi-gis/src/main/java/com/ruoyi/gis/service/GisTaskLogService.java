package com.ruoyi.gis.service;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.domain.GisTaskLog;
import com.ruoyi.gis.mapper.GisTaskLogMapper;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;

/**
 * 任务日志服务（API-403 日志尾部）。
 *
 * <p>依据：详细设计 §6.8。只读，不写——写入由任务执行线程经 {@code TaskContext#log} 完成，
 * 这样「谁在跑任务」与「谁在看日志」在数据源与事务上完全分开。</p>
 *
 * @author 项目实施组
 */
@Service
public class GisTaskLogService {

    /** 默认尾部行数 */
    private static final int DEFAULT_LIMIT = 200;
    /** 尾部行数上限（防止一次拉爆内存） */
    private static final int MAX_LIMIT = 2000;

    private final GisTaskLogMapper taskLogMapper;

    public GisTaskLogService(GisTaskLogMapper taskLogMapper) {
        this.taskLogMapper = taskLogMapper;
    }

    /**
     * 查询任务日志尾部。
     *
     * @param taskId 任务 ID
     * @param limit  条数（缺省 200，上限 2000）
     * @return 日志行（时间正序），无日志返回空集合
     */
    @DataSource(DataSourceType.SLAVE)
    public List<GisTaskLog> tail(Long taskId, Integer limit) {
        if (taskId == null) {
            return Collections.emptyList();
        }
        int n = limit == null || limit <= 0 ? DEFAULT_LIMIT : Math.min(limit, MAX_LIMIT);
        List<GisTaskLog> rows = taskLogMapper.selectTail(taskId, n);
        return rows == null ? Collections.emptyList() : rows;
    }
}
