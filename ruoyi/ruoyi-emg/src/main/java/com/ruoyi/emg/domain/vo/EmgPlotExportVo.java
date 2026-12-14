package com.ruoyi.emg.domain.vo;

/**
 * 异步导出任务（API-E312/E805 出参）。
 *
 * <p>导出必须是异步：一个房间可能有 5000 个图形，同步序列化 GeoJSON 会超过 §6.11 表 6-20
 * 的 5 秒超时，且导出期间占用请求线程。返回 taskId 后由前端轮询平台任务状态，
 * 任务本身经 SPI-09 执行，业务侧不重复实现任务调度（详设 §3.2 表 3-2）。</p>
 *
 * @param taskId 平台任务号
 *
 * @author 项目实施组
 */
public record EmgPlotExportVo(String taskId) {
}
