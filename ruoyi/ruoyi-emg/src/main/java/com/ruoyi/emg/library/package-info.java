/**
 * 库域（B2 交付范围：API-E401—E610）。
 *
 * <p>依据：详设 V1.0 §6.6 动作接口（表 6-11）、§6.7 图标与模板接口（表 6-12/6-13）、
 * §5.6 图标与模板 DDL（代码 5-4）、业务方案 §5.7—§5.10。
 * 本批实现动作库与绑定、图标库、三套模板与模板应用，表结构由
 * {@code sql/emg/E1_3__library_domain.sql} 创建。</p>
 *
 * <h3>本包结构</h3>
 * <ul>
 *   <li>{@link com.ruoyi.emg.library.EmgActionService}：E401—E406（动作库 CRUD 与图形绑定）；</li>
 *   <li>{@link com.ruoyi.emg.library.EmgIconService}：E501—E508（分类树、分页、上传、检索、导入、文件流）；</li>
 *   <li>{@link com.ruoyi.emg.library.EmgTemplateService}：E601—E610（事件/文本/卡片模板与应用、预览）；</li>
 *   <li>{@link com.ruoyi.emg.library.EmgIconContentGuard}：SVG 内容安全（6107）与 PNG 格式/尺寸校验（6106）；</li>
 *   <li>{@link com.ruoyi.emg.library.EmgActionParamsValidator}：四类动作的参数取值域（6018）；</li>
 *   <li>{@link com.ruoyi.emg.library.EmgCardTemplateResolver}：E310 的库域实现（模板渲染为卡片取值）。</li>
 * </ul>
 *
 * <h3>必须复用的地基（不得另建）</h3>
 * <ul>
 *   <li>{@code com.ruoyi.emg.log.EmgRoomEventService#append}：动作绑定与模板应用的留痕 + 广播唯一入口；</li>
 *   <li>{@code com.ruoyi.emg.collab.EmgRoomLookup} / {@code EmgRoomAccessGuard}：房间可写与席位判权；</li>
 *   <li>{@code com.ruoyi.emg.plot.EmgPlotPermEvaluator}：图形级可编辑与锁定判定（绑定动作前）；</li>
 *   <li>{@code com.ruoyi.emg.plot.EmgPlotGeoJsonValidator}：模板图元落库前的几何校验（不另写一套）；</li>
 *   <li>{@code com.ruoyi.emg.service.spi.EmgAssetSpiAdapter}（SPI-05）：位图图标落平台存储，库内不存二进制。</li>
 * </ul>
 *
 * <h3>实时消息触发点</h3>
 * <p>动作绑定/解绑写 {@code EmgWsMessageType.PLOT_ACTION}（载荷为「图形标识 + 绑定列表」）；
 * 模板应用写一条汇总留痕（{@code opType=UPDATE}）并广播 {@code PLOT_ADD}（载荷为本次新建的图形标识）。
 * 两者都经 {@code EmgRoomEventService.append} 取号，序号与实时流、回放完全同源。</p>
 *
 * <h3>与文档的已知取舍（详见各类 Javadoc）</h3>
 * <ul>
 *   <li>个人图标只对属主可见，而不是「上传者与其部门」：emg_icon 没有 dept_id 列（代码 5-4 也没有），
 *       逐条回查平台用户目录会把一次列表查询变成 N 次平台调用，且独立部署时目录可能不可用；</li>
 *   <li>批次导入（E507）改为 JSON 清单而不是压缩包：压缩包解析需要解压库与 Zip Slip 防护，
 *       而本批不允许引入新依赖；「按分类编码映射」的核心语义保留；</li>
 *   <li>卡片字段 source=api 暂不外呼：业务侧没有受控的 HTTP 客户端与超时策略，
 *       统一降级为占位符（详设 §4.4 末段「超时降级占位符」的口径）；</li>
 *   <li>接口创建的模板一律 PERSONAL，系统预置模板只随迁移脚本发布；PERSONAL 不允许设为默认
 *       （默认模板是全局初值，库层的部分唯一索引也只覆盖 SYSTEM）；</li>
 *   <li>动作删除分两段：内置或已被引用的动作返回 6118 由调用方改为停用；
 *       未被引用的自定义动作才物理删除（动作是字典数据，无引用残留只会污染面板）。</li>
 * </ul>
 *
 * @author 项目实施组
 */
package com.ruoyi.emg.library;
