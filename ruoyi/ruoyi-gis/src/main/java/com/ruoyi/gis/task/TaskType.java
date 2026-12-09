package com.ruoyi.gis.task;

/**
 * 任务类型。
 *
 * <p>依据：详细设计 §8.2.2 表 8-3（并发配额与超时）。
 * 每个类型自带并发配额与超时阈值，派发器据此控制实际并行度。</p>
 *
 * @author 项目实施组
 */
public enum TaskType {

    /** SHP 入库：2 并发 / 60 分钟 / 1GB */
    SHP_IMPORT(2, 60, 1024),
    /** CAD 配准：2 并发 / 60 分钟 / 1GB */
    CAD_IMPORT(2, 60, 1024),
    /** 影像处理：2 并发 / 120 分钟 / 4GB */
    RASTER_PROCESS(2, 120, 4096),
    /** OSGB 转 3D Tiles：1 并发 / 720 分钟 / 8GB */
    OSGB_CONVERT(1, 720, 8192),
    /** BIM 转换：1 并发 / 240 分钟 / 4GB */
    BIM_CONVERT(1, 240, 4096),
    /** 地形瓦片生成：1 并发 / 240 分钟 / 4GB */
    TERRAIN_BUILD(1, 240, 4096),
    /** MVT 发布：2 并发 / 30 分钟 / 512MB */
    MVT_PUBLISH(2, 30, 512),
    /** 要素导出：2 并发 / 30 分钟 / 1GB */
    FEATURE_EXPORT(2, 30, 1024),
    /** 检索结果导出：2 并发 / 30 分钟 / 1GB */
    SEARCH_EXPORT(2, 30, 1024);

    /** 并发配额 */
    private final int concurrency;
    /** 超时阈值（分钟） */
    private final int timeoutMinutes;
    /** 单任务内存估算（MB），用于调度决策与文档核对 */
    private final int memoryMb;

    TaskType(int concurrency, int timeoutMinutes, int memoryMb) {
        this.concurrency = concurrency;
        this.timeoutMinutes = timeoutMinutes;
        this.memoryMb = memoryMb;
    }

    public int getConcurrency() {
        return concurrency;
    }

    public int getTimeoutMinutes() {
        return timeoutMinutes;
    }

    public int getMemoryMb() {
        return memoryMb;
    }
}
