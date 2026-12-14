package com.ruoyi.gis.mapper;

import com.ruoyi.gis.domain.GisTaskLog;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 任务日志 Mapper（PostgreSQL，表 gis_task_log）。
 *
 * <p><b>为什么单独一个 Mapper</b>：日志是高写入、按 taskId 尾部读的独立表，
 * 与任务主表的更新频率差两个数量级，放一起会让任务表的行锁竞争加剧。</p>
 *
 * @author 项目实施组
 */
public interface GisTaskLogMapper {

    /**
     * 追加一行日志。
     *
     * @param log 日志行
     * @return 影响行数
     */
    int insertLog(GisTaskLog log);

    /**
     * 查询任务日志尾部（按主键倒序取 limit 条，SQL 内翻回正序）。
     *
     * @param taskId 任务 ID
     * @param limit  条数上限
     * @return 日志行（按时间正序）
     */
    List<GisTaskLog> selectTail(@Param("taskId") Long taskId, @Param("limit") int limit);
}
