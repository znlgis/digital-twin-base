package com.ruoyi.emg.scheme;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgDataSourceContext;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgScheme;
import com.ruoyi.emg.domain.entity.EmgSchemeVersion;
import com.ruoyi.emg.mapper.EmgSchemeMapper;
import com.ruoyi.emg.mapper.EmgSchemeVersionMapper;
import com.ruoyi.emg.plot.EmgReplayBaseProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 回放首帧底图提供者实现（E804 的方案域侧）。
 *
 * <p>依据：业务方案表 5-5「首帧来源：版本快照或空图」与详设 §8.5 步骤 3
 * 「加载最近版本快照摘要，快照缺失回退到全量留痕」。接口由 P3 定义（
 * {@link EmgReplayBaseProvider}），本类是 P4 的平台侧实现，装配后 E804 的
 * {@code base.mode} 从 {@code EMPTY} 变为 {@code SNAPSHOT}。</p>
 *
 * <h3>为什么按 fromSeq 选快照</h3>
 * <p>接口注释已说明：回放可以从任意序号开始（拖动进度条），要选「不晚于该序号」的最近快照。
 * 实现把这件事交给 SQL（{@code selectSnapshotForReplay}），因为它要按
 * {@code snapshot_seq DESC} 取一行，在 Java 侧做会变成「取全部版本再过滤」。</p>
 *
 * <h3>为什么找不到快照要回 EMPTY 而不是 null</h3>
 * <p>接口契约要求「无法确定时返回空图对象（不得返回 null）」，调用方
 * {@code EmgPlotLogServiceImpl#resolveBase} 虽有 null 兜底，但返回 null 会让
 * 「没有方案」与「实现有 bug」在日志里无法区分。这里的 EMPTY 对象带
 * {@code reason} 字段说明原因（无房间 / 无方案 / 无快照），排障时一眼可见。</p>
 *
 * <h3>为什么返回 plots 而不是整份快照</h3>
 * <p>首帧只需要图形数组：meta/view 与回放无关，actions 由 bindId 在客户端按需播放。
 * 只回 plots 能让首帧响应与「留痕增量」的体量可比，20MB 快照也不会在每次拖动进度条时
 * 整份传输（拖动会反复请求首帧）。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgSchemeReplayBaseProvider implements EmgReplayBaseProvider {

    private static final Logger log = LoggerFactory.getLogger(EmgSchemeReplayBaseProvider.class);

    /** 首帧模式：快照 */
    private static final String MODE_SNAPSHOT = "SNAPSHOT";

    /** 首帧模式：空图 */
    private static final String MODE_EMPTY = "EMPTY";

    private final EmgRoomLookup roomLookup;
    private final EmgSchemeMapper schemeMapper;
    private final EmgSchemeVersionMapper versionMapper;
    private final ObjectMapper objectMapper;

    /**
     * 构造提供者。
     *
     * @param roomLookup    房间读取原语
     * @param schemeMapper  方案 Mapper
     * @param versionMapper 版本 Mapper
     * @param objectMapper  JSON 解析器
     */
    public EmgSchemeReplayBaseProvider(EmgRoomLookup roomLookup, EmgSchemeMapper schemeMapper,
                                       EmgSchemeVersionMapper versionMapper, ObjectMapper objectMapper) {
        this.roomLookup = roomLookup;
        this.schemeMapper = schemeMapper;
        this.versionMapper = versionMapper;
        this.objectMapper = objectMapper;
    }

    /**
     * 返回回放首帧底图。
     *
     * @param roomNo  房间号
     * @param fromSeq 回放起点序号（不含）
     * @return 底图对象，永不为 null
     */
    @Override
    public Map<String, Object> base(String roomNo, long fromSeq) {
        if (roomNo == null || roomNo.isBlank()) {
            return empty("房间号为空");
        }
        EmgRoom room = roomLookup.findRoom(roomNo);
        if (room == null) {
            return empty("房间不存在");
        }
        EmgScheme scheme = EmgDataSourceContext.runOnSlave(
                () -> schemeMapper.selectLatestByRoom(room.getRoomId()));
        if (scheme == null) {
            return empty("房间没有归档方案");
        }
        EmgSchemeVersion version = EmgDataSourceContext.runOnSlave(
                () -> versionMapper.selectSnapshotForReplay(scheme.getSchemeId(), fromSeq));
        if (version == null) {
            return empty("方案没有可用快照");
        }
        if (version.getSnapshotData() == null || version.getSnapshotData().isBlank()) {
            return empty("版本快照正文为空");
        }
        try {
            JsonNode snapshot = objectMapper.readTree(version.getSnapshotData());
            JsonNode plots = snapshot.get("plots");
            Map<String, Object> base = new LinkedHashMap<>();
            base.put("mode", MODE_SNAPSHOT);
            base.put("schemeId", scheme.getSchemeId());
            base.put("schemeNo", scheme.getSchemeNo());
            base.put("versionNo", version.getVersionNo());
            base.put("snapshotSeq", version.getSnapshotSeq() == null ? 0L : version.getSnapshotSeq());
            base.put("plotCount", version.getPlotCount() == null ? 0 : version.getPlotCount());
            base.put("plots", plots == null ? List.of() : objectMapper.convertValue(plots, Object.class));
            return base;
        } catch (Exception e) {
            log.warn("回放首帧快照解析失败，降级为空图：roomNo={}, schemeId={}, cause={}",
                    roomNo, scheme.getSchemeId(), e.getMessage());
            return empty("快照解析失败");
        }
    }

    /**
     * 构造空图底图。
     *
     * @param reason 原因
     * @return 空图对象
     */
    private Map<String, Object> empty(String reason) {
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("mode", MODE_EMPTY);
        base.put("reason", reason);
        base.put("plots", List.of());
        return base;
    }
}
