package com.ruoyi.emg.scheme;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ruoyi.emg.collab.EmgDataSourceContext;
import com.ruoyi.emg.collab.EmgRoomSeqService;
import com.ruoyi.emg.domain.entity.EmgPlot;
import com.ruoyi.emg.domain.entity.EmgPlotAction;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.mapper.EmgPlotActionMapper;
import com.ruoyi.emg.mapper.EmgPlotMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

/**
 * 版本快照构建器（E701 的第 3 步）。
 *
 * <p>依据：详设 §4.5 表 4-6「版本快照与回放模型」与 §8.6 表 8-7 第 3 步
 * 「读取图形、动作、视图，组装快照」。</p>
 *
 * <h3>快照包含什么、不包含什么</h3>
 * <ul>
 *   <li>meta：方案号、名称、事件类型、行政区划、版本号、来源房间号；</li>
 *   <li>view：房间初始视图（emg_room.map_view 原样带入，坐标与图层显隐都在里面）；</li>
 *   <li>plots：有效图形的几何、样式、层号、锁定、权限作用域、图标/文本/卡片模板引用；</li>
 *   <li>actions：动作绑定（含动作库类型与参数），按 plot_id 关联；</li>
 *   <li>checksum：快照正文的 SHA-256。</li>
 * </ul>
 * <p><b>不包含留痕明细</b>：详设 §4.5 明确「留痕由 emg_plot_log 独立承载，回放时按序号动态叠加」。
 * 把留痕塞进快照会让快照随房间时长线性膨胀（单房间 20 万条），必然撞 20MB 上限。</p>
 *
 * <h3>为什么检查 20MB</h3>
 * <p>表 8-7 第 3 步的失败分支是「图形量超限返回 6119」，而 §5.6 异常处理给的是
 * 「快照超过 20MB 返回 6028」。两处冲突取 6028（它是专门为体积定义的码，
 * 6119 是「快照或模板处理失败」的兜底码，语义更模糊）。判定用生成后的
 * UTF-8 字节数而不是字符数：中文名与 style 里的中文会让字符数严重低估体积。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgSchemeSnapshotBuilder {

    /** 快照上限默认 20MB（§5.6 异常处理） */
    private final long maxSnapshotBytes;

    private final EmgPlotMapper plotMapper;
    private final EmgPlotActionMapper actionMapper;
    private final EmgRoomSeqService seqService;
    private final ObjectMapper objectMapper;

    /**
     * 构造构建器。
     *
     * @param plotMapper        图形 Mapper
     * @param actionMapper      绑定 Mapper
     * @param seqService        序号服务（取冻结时的房间最大序号）
     * @param objectMapper      JSON 序列化器
     * @param maxSnapshotBytes  快照体积上限，默认 20MB
     */
    public EmgSchemeSnapshotBuilder(EmgPlotMapper plotMapper, EmgPlotActionMapper actionMapper,
                                    EmgRoomSeqService seqService, ObjectMapper objectMapper,
                                    @Value("${emg.scheme.snapshot-max-bytes:20971520}") long maxSnapshotBytes) {
        this.plotMapper = plotMapper;
        this.actionMapper = actionMapper;
        this.seqService = seqService;
        this.objectMapper = objectMapper;
        this.maxSnapshotBytes = maxSnapshotBytes;
    }

    /**
     * 构建版本快照。
     *
     * @param room        来源房间
     * @param schemeNo    方案编号
     * @param schemeName  方案名称
     * @param eventType   事件类型
     * @param regionCode  行政区划，可空
     * @param versionNo   版本号
     * @param viewerId    归档人（用于可见图形过滤）
     * @param viewerDeptId 归档人部门，可空
     * @param viewerIsOwner 是否房主
     * @return 快照结果（正文、摘要、体积、图形数、动作数、序号）
     * @throws EmgBizException 体积累计超限抛 6028；序列化失败抛 6027
     */
    public Snapshot build(EmgRoom room, String schemeNo, String schemeName, String eventType,
                          String regionCode, int versionNo, Long viewerId, Long viewerDeptId,
                          boolean viewerIsOwner) {
        List<EmgPlot> plots = EmgDataSourceContext.runOnSlave(
                () -> plotMapper.selectVisibleByRoom(room.getRoomId(), viewerId, viewerDeptId, viewerIsOwner));
        List<EmgPlotAction> actions = EmgDataSourceContext.runOnSlave(
                () -> actionMapper.selectActiveByRoom(room.getRoomId()));
        ObjectNode root = objectMapper.createObjectNode();
        ObjectNode meta = root.putObject("meta");
        meta.put("schemeNo", schemeNo);
        meta.put("schemeName", schemeName);
        meta.put("eventType", eventType);
        if (regionCode != null) {
            meta.put("regionCode", regionCode);
        }
        meta.put("versionNo", versionNo);
        meta.put("roomNo", room.getRoomNo());
        meta.put("eventName", room.getEventName());
        meta.put("plotCount", plots.size());
        meta.put("actionCount", actions.size());
        meta.put("createdAt", java.time.OffsetDateTime.now().toString());

        ObjectNode view = root.putObject("view");
        if (room.getMapView() != null && !room.getMapView().isBlank()) {
            try {
                view.set("state", objectMapper.readTree(room.getMapView()));
            } catch (Exception e) {
                // 视图非法不应阻断归档：回放时前端会退回默认视图（§8.2 的降级口径）
                view.put("state", room.getMapView());
            }
        }

        ArrayNode plotArray = root.putArray("plots");
        for (EmgPlot plot : plots) {
            ObjectNode item = plotArray.addObject();
            item.put("plotId", plot.getPlotId().toString());
            item.put("plotType", plot.getPlotType());
            setJsonOrNull(item, "geom", plot.getGeom());
            setJsonOrNull(item, "style", plot.getStyle());
            item.put("zindex", plot.getZindex());
            item.put("locked", Boolean.TRUE.equals(plot.getLocked()));
            item.put("visible", !Boolean.FALSE.equals(plot.getVisible()));
            item.put("permScope", plot.getPermScope());
            if (plot.getIconId() != null) {
                item.put("iconId", plot.getIconId());
            }
            if (plot.getTextId() != null) {
                item.put("textId", plot.getTextId());
            }
            if (plot.getCardTplId() != null) {
                item.put("cardTplId", plot.getCardTplId());
            }
            item.put("versionNo", plot.getVersionNo());
            item.put("createdBy", plot.getCreatedBy());
        }

        ArrayNode actionArray = root.putArray("actions");
        for (EmgPlotAction action : actions) {
            ObjectNode item = actionArray.addObject();
            item.put("bindId", action.getBindId());
            item.put("plotId", action.getPlotId().toString());
            item.put("actionId", action.getActionId());
            item.put("actionType", action.getActionType());
            item.put("actionName", action.getActionName());
            setJsonOrNull(item, "params", action.getParams());
            item.put("durationMs", action.getDurationMs());
            item.put("loopCount", action.getLoopCount());
        }
        root.putObject("legends");

        String json;
        try {
            json = objectMapper.writeValueAsString(root);
        } catch (Exception e) {
            throw new EmgBizException(EmgErrorCode.SNAPSHOT_FAILED, "快照序列化失败", e);
        }
        int size = json.getBytes(StandardCharsets.UTF_8).length;
        if (size > maxSnapshotBytes) {
            throw new EmgBizException(EmgErrorCode.SNAPSHOT_TOO_LARGE,
                    "快照 " + size + " 字节，超过上限 " + maxSnapshotBytes);
        }
        long seq = seqService.currentMaxSeq(room.getRoomId());
        return new Snapshot(json, sha256(json), size, plots.size(), actions.size(), seq);
    }

    /**
     * 把 JSON 文本写入节点；非法时以文本形式保留，避免整份快照构建失败。
     *
     * @param parent 父节点
     * @param field  字段名
     * @param json   JSON 文本
     */
    private void setJsonOrNull(ObjectNode parent, String field, String json) {
        if (json == null || json.isBlank()) {
            return;
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            parent.set(field, node);
        } catch (Exception e) {
            parent.put(field, json);
        }
    }

    /**
     * 计算 SHA-256。
     *
     * @param text 文本
     * @return 十六进制摘要
     */
    private String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new EmgBizException(EmgErrorCode.SNAPSHOT_FAILED, "快照摘要计算失败", e);
        }
    }

    /**
     * 快照构建结果。
     *
     * @param json        快照正文
     * @param checksum    SHA-256 摘要
     * @param size        字节数
     * @param plotCount   图形数
     * @param actionCount 动作数
     * @param seq         冻结时房间最大序号
     */
    public record Snapshot(String json, String checksum, int size, int plotCount, int actionCount, long seq) {
    }

    /**
     * 版本号与摘要拼出的对象存储文件名（§4.5 表 4-7「命名规则」）。
     *
     * @param schemeNo  方案编号
     * @param versionNo 版本号
     * @param checksum  SHA-256
     * @return 文件名，如 {@code SC202601130001_1_9f86d081.json}
     */
    public static String objectName(String schemeNo, int versionNo, String checksum) {
        String prefix = checksum == null || checksum.length() < 8 ? "00000000" : checksum.substring(0, 8);
        return schemeNo + "_" + versionNo + "_" + prefix + ".json";
    }
}
