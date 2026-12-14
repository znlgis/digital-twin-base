/**
 * 标绘域（P3 / B1 交付范围）。
 *
 * <p>依据：详设 V1.0 §2.2 表 2-2、§6.5 标绘接口（API-E301—E312）、§6.9 留痕与回放
 * （API-E801—E806）、§8.4 冲突处理、§8.5 留痕与回放、业务方案 §5.4/§5.5。</p>
 *
 * <h3>本包结构</h3>
 * <ul>
 *   <li>{@link com.ruoyi.emg.plot.EmgPlotService} 与其实现：E301—E312 的编排、
 *       判权、事务与留痕；</li>
 *   <li>{@link com.ruoyi.emg.plot.EmgPlotLogService} 与其实现：E801—E806 的留痕查询、回放与导出；</li>
 *   <li>{@link com.ruoyi.emg.plot.EmgPlotGeoJsonValidator}：几何校验（点/线/面节点数、闭合、面积、4490）；</li>
 *   <li>{@link com.ruoyi.emg.plot.EmgPlotPermEvaluator}：图形级可见/可编辑/锁定判定；</li>
 *   <li>{@link com.ruoyi.emg.plot.EmgPlotAudienceResolver}：受限图形的实时消息受众（ACB-08）；</li>
 *   <li>{@link com.ruoyi.emg.plot.EmgPlotImportParser} / {@code EmgPlotImportChunkWriter}：导入解析与分批写入；</li>
 *   <li>{@link com.ruoyi.emg.plot.EmgPlotCardResolver}：卡片渲染（P4 库域实现）；</li>
 *   <li>{@link com.ruoyi.emg.plot.EmgReplayBaseProvider}：回放首帧快照（P4 方案域实现）。</li>
 * </ul>
 *
 * <h3>必须复用的地基（不得另建）</h3>
 * <ul>
 *   <li>{@code com.ruoyi.emg.log.EmgRoomEventService#append}：取号 + 写 emg_plot_log + 广播
 *       的唯一入口。本包所有写操作都在同一事务内调用它，禁止自建计数器或事件表；</li>
 *   <li>{@code com.ruoyi.emg.collab.EmgRoomBroadcaster}：广播出口（带受众重载用于受限图形），
 *       禁止直接操作 WebSocket 会话；</li>
 *   <li>{@code com.ruoyi.emg.collab.EmgRoomLookup} / {@code EmgRoomAccessGuard}：
 *       房间状态与席位权限判定；</li>
 *   <li>{@code com.ruoyi.emg.service.spi.EmgTaskSpiAdapter}：导出走 SPI-09，
 *       不经业务侧自建任务调度。</li>
 * </ul>
 *
 * <h3>P3 补齐的约定（P2 留给本阶段的三个待定项）</h3>
 * <ol>
 *   <li><b>6013 带最新内容</b>：{@code EmgBizException} 增加 data 载体，
 *       {@code EmgExceptionHandler} 仅在 data 非空时输出；其余失败仍严格只有 code/msg/traceId；</li>
 *   <li><b>图形锁的授权者口径</b>：房主、图形级 EDIT 授权（USER/DEPT）、创建者三类可越过锁定；
 *       显隐不受锁定约束（F7-04「锁定与显隐相互独立」），删除与层级受约束；</li>
 *   <li><b>显隐只写留痕不改 emg_plot.visible</b>：E305 写 HIDE/SHOW 留痕并广播 PLOT_VISIBLE，
 *       库里 visible 列保留为「默认可见」语义。</li>
 * </ol>
 *
 * <h3>实时消息载荷契约（bizdes §6.10 表 6-19）</h3>
 * <ul>
 *   <li>{@code PLOT_ADD}：{@code plot} —— 完整图形对象（E302、E311 汇总消息）；</li>
 *   <li>{@code PLOT_UPDATE}：{@code plotId、patch、versionNo} —— E303 与 E308/E309（授权变更以
 *       patch.perms 表达，bizsol §5.5「合并广播一条 PLOT_UPDATE」）；</li>
 *   <li>{@code PLOT_DELETE}：{@code plotId}；</li>
 *   <li>{@code PLOT_VISIBLE}：{@code plotId、visible、userId}；</li>
 *   <li>{@code PLOT_LOCK}：{@code plotId、locked}；</li>
 *   <li>{@code PLOT_ZINDEX}：{@code items}（plotId + zindex 数组）；</li>
 *   <li>{@code LOG_APPEND}：{@code logId、seq} 由 append 注入每条领域消息，回放/补拉中
 *       无领域类型的留痕行以本类型下发；</li>
 *   <li>{@code PLOT_ACTION} / {@code PLOT_CARD}：属动作域（E405/E406）与库域（E608）的触发点，
 *       B1 只提供消息类型与 append 通路；对应域写入时应传 {@code EmgWsMessageType.PLOT_ACTION} /
 *       {@code PLOT_CARD}，载荷分别为「图形标识 + 绑定列表」「图形标识 + 卡片模板标识」
 *       （详设表 6-19 未逐字段展开，按表 6-18 的负载要点实现）。</li>
 * </ul>
 *
 * <h3>与文档的已知取舍（详见各类 Javadoc）</h3>
 * <ul>
 *   <li>「1 秒内多次 MOVE 合并为一条留痕」与「留痕不可改不可删 + 逐条写入」冲突：取详设口径
 *       （逐条留痕、逐条广播），拖动风暴由前端松手后只提交一次解决；</li>
 *   <li>LOG_APPEND 不单独占用序号：一次写操作 = 一条留痕 = 一条领域消息，append 自动注入
 *       logId 与 seq，客户端收到领域消息即可追加时间轴；</li>
 *   <li>ROLE 授权只存不判：成员快照没有角色 ID，按 fail-closed 处理，待 P4/平台补角色来源；</li>
 *   <li>E309 批量授权上限取详设表 6-9 的 500（业务方案表 5-7 的 200 是层级重排粒度）。</li>
 * </ul>
 *
 * @author 项目实施组
 */
package com.ruoyi.emg.plot;