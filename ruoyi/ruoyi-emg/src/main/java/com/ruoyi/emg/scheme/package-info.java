/**
 * 方案域（B3 交付范围：API-E701—E712）。
 *
 * <p>依据：详设 V1.0 §6.8 方案接口（表 6-14/6-15/6-16）、§8.6 归档与发布时序（表 8-7/8-8）、
 * §4.5 版本快照与回放模型（表 4-6/4-7）、业务方案 §5.6（表 5-8/5-9/5-10）。
 * 表结构由 {@code sql/emg/E1_4__scheme_domain.sql} 创建。</p>
 *
 * <h3>本包结构</h3>
 * <ul>
 *   <li>{@link com.ruoyi.emg.scheme.EmgSchemeService}：E701—E712 的编排、状态机与判权；</li>
 *   <li>{@link com.ruoyi.emg.scheme.EmgSchemeSnapshotBuilder}：快照组装（meta/view/plots/actions/checksum，20MB 上限）；</li>
 *   <li>{@link com.ruoyi.emg.scheme.EmgSchemeSnapshotUploader}：快照文件异步上传（SPI-05，事务提交后执行）；</li>
 *   <li>{@link com.ruoyi.emg.scheme.EmgSchemeMaterializer}：物化为平台图层（SPI-01 注册 + SPI-02 批量写，失败留可重试标记）；</li>
 *   <li>{@link com.ruoyi.emg.scheme.EmgGeoJsonWktConverter}：GeoJSON 转 WKT（SPI-02 只收 WKT，业务侧不引 JTS）；</li>
 *   <li>{@link com.ruoyi.emg.scheme.EmgSchemeReplayBaseProvider}：E804 的快照首帧实现（装配后 base.mode=SNAPSHOT）。</li>
 * </ul>
 *
 * <h3>必须复用的地基（不得另建）</h3>
 * <ul>
 *   <li>{@code com.ruoyi.emg.log.EmgRoomEventService}：方案域不改事件模型，回放增量直接读留痕表；</li>
 *   <li>{@code com.ruoyi.emg.collab.EmgRoomSeqService#currentMaxSeq}：快照冻结序号（回放首帧的选择依据）；</li>
 *   <li>{@code com.ruoyi.emg.mapper.EmgRoomEventMapper#selectSeqRange} 与 {@code EmgEventEnvelopeMapper}：E712 增量事件；</li>
 *   <li>{@code com.ruoyi.emg.mapper.EmgPlotMapper#selectVisibleByRoom}：归档取可见图形；</li>
 *   <li>{@code com.ruoyi.emg.service.spi.*}：SPI-05 资产、SPI-08 审计、SPI-09 异步任务、SPI-01/02 图层与要素。</li>
 * </ul>
 *
 * <h3>与文档的已知取舍（详见各类 Javadoc）</h3>
 * <ul>
 *   <li><b>归档不改房间状态</b>：ACB-09 要求同一房间连续归档形成版本 1/2/3，若首次归档即把房间置为
 *       ARCHIVED，第二次归档会被 requireWritable 拒绝，验收项不成立；房间归档态改由显式关闭/运维触发；</li>
 *   <li><b>快照正文库内保存</b>：详设 §6.7 说「库内只存路径」，但 §5.6 又要求版本详情可还原、重放以快照为首帧；
 *       只存路径会让对象存储不可用时历史版本全部不可读。因此库内保存正文（受 20MB 上限约束），
 *       对象存储副本只用于下载导出，文件状态由 snapshot_status 表达（PENDING/READY/FAILED）；</li>
 *   <li><b>E708 无检索条件返回 6001</b>：表 6-14 写 6103（分页参数非法），但缺的是检索条件不是分页参数；
 *       用 6103 会让前端提示「分页参数不正确」，与真实原因不符；</li>
 *   <li><b>恢复一律回到 DRAFT</b>：业务方案表 5-8 只规定 ARCHIVED 恢复后回到草稿；
 *       其余状态恢复后同样回草稿，因为恢复产生的是未发布的新内容；</li>
 *   <li><b>物化在快照上执行</b>：物化读版本快照而不是实时图形，保证「物化的是归档时的成果」，
 *       这也让重复物化具备幂等基础。</li>
 * </ul>
 *
 * @author 项目实施组
 */
package com.ruoyi.emg.scheme;
