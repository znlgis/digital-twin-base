package com.ruoyi.emg.service.spi;

/**
 * SPI 调用策略表（超时、重试、是否只读）。
 *
 * <p>依据：详设 V1.0 §3.2 表 3-2「SPI 调用与降级策略」逐行落地。把三张表（超时、重试、
 * 降级）收敛成一个枚举，是让「策略」成为可审阅的代码而不是散落在各适配器里的魔法数字：
 * 评审时对着表 3-2 逐行核对即可。</p>
 *
 * <h3>重试次数与「写不重试」的冲突</h3>
 * 表 3-2 给 SPI-01/05/06 也写了「重试 1 次」，但同节正文明确「只读类接口允许重试，
 * 写类接口一律不自动重试，避免重复注册图层或重复物化要素」。两处冲突时以正文为准：
 * 本枚举的 {@code retries} 表示<b>只读方法</b>的重试次数；写方法在 {@link EmgSpiInvoker}
 * 里一律按 0 次执行，并把这个决定写进调用日志的指标里，便于回看「为什么这次没重试」。</p>
 *
 * <h3>超时值与契约 javadoc 的差异</h3>
 * SPI 接口 javadoc 给的超时（如 SPI-05 30 秒、SPI-08 1 秒）是平台侧承诺；
 * 表 3-2 给的是<b>业务侧</b>的等待上限。两者不一致时业务取表 3-2（更短或更贴合场景），
 * 理由：业务等待越久，网关与外层调用方越容易先超时，反而拿不到 6032 这种可展示的错误码。</p>
 *
 * @author 项目实施组
 */
public enum EmgSpiCallPolicy {

    /** SPI-01 图层注册与样式：3 秒，只读重试 1 次；失败记录待补偿 */
    LAYER("SPI-01", 3_000L, 1),

    /** SPI-02 要素批量物化：10 秒，写操作不重试；失败转异步补偿 */
    FEATURE("SPI-02", 10_000L, 0),

    /** SPI-03 空间查询：5 秒，只读重试 1 次；失败返回空集 */
    SPATIAL_QUERY("SPI-03", 5_000L, 1),

    /** SPI-04 坐标转换：1 秒，重试 2 次；失败抛 6032 阻断当前操作 */
    CRS("SPI-04", 1_000L, 2),

    /** SPI-05 资产存储：10 秒，写操作不重试；失败转本地暂存 */
    ASSET("SPI-05", 10_000L, 1),

    /** SPI-06 视图快照：3 秒，写操作不重试；失败退化为默认视图 */
    BOOKMARK("SPI-06", 3_000L, 1),

    /** SPI-07 出图：30 秒，写操作不重试；失败返回任务号或 6032 */
    PRINT("SPI-07", 30_000L, 0),

    /** SPI-08 审计：2 秒，重试 2 次；失败落本地审计队列 */
    AUDIT("SPI-08", 2_000L, 2),

    /** SPI-09 异步任务：5 秒，写操作不重试；失败抛 6032 */
    TASK("SPI-09", 5_000L, 1),

    /** SPI-10 图层权限：2 秒，只读重试 1 次；失败按最小权限拒绝 */
    PERMISSION("SPI-10", 2_000L, 1),

    /** SPI-11 地图指令：1 秒，不重试；失败由前端忽略指令 */
    MAP_COMMAND("SPI-11", 1_000L, 0),

    /** SPI-12 平台字典：2 秒，只读重试 1 次；失败用本地缓存快照 */
    DICT("SPI-12", 2_000L, 1);

    private final String spiId;
    private final long timeoutMs;
    private final int retries;

    EmgSpiCallPolicy(String spiId, long timeoutMs, int retries) {
        this.spiId = spiId;
        this.timeoutMs = timeoutMs;
        this.retries = retries;
    }

    /**
     * SPI 编号，如 SPI-01。
     *
     * @return 编号
     */
    public String getSpiId() {
        return spiId;
    }

    /**
     * 单次调用超时毫秒。
     *
     * @return 超时
     */
    public long getTimeoutMs() {
        return timeoutMs;
    }

    /**
     * 只读方法允许的重试次数。
     *
     * @return 重试次数，写方法固定按 0 处理
     */
    public int getRetries() {
        return retries;
    }
}
