package com.ruoyi.emg.scheme;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgDataSourceContext;
import com.ruoyi.emg.domain.entity.EmgScheme;
import com.ruoyi.emg.domain.entity.EmgSchemeVersion;
import com.ruoyi.emg.domain.enums.EmgMaterializeStatus;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.mapper.EmgSchemeMapper;
import com.ruoyi.emg.service.spi.EmgFeatureSpiAdapter;
import com.ruoyi.emg.service.spi.EmgLayerSpiAdapter;
import com.ruoyi.gis.spi.dto.FeatureBatchCmd;
import com.ruoyi.gis.spi.dto.FeatureDto;
import com.ruoyi.gis.spi.dto.FeatureSaveResult;
import com.ruoyi.gis.spi.dto.LayerRegisterCmd;
import com.ruoyi.gis.spi.enums.GeometryType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 方案物化为平台图层（E711）。
 *
 * <p>依据：详设 §6.8 表 6-15 与 §8.6 末段「依次经 SPI-01 调用注册图层、经 SPI-02 调用
 * 批量写入要素。两处调用都不自动重试，失败时保留物化标记为待重试」。</p>
 *
 * <h3>为什么失败要写库再抛异常</h3>
 * <p>物化的失败状态是<b>持久事实</b>：运维需要在方案列表里看到「哪些方案物化失败」并手工重试。
 * 如果只抛 6032 不落状态，异常被前端弹窗消化后就再无痕迹，重试入口也无从判断
 * 上次失败在哪一步（图层注册失败 vs 要素写入失败）。因此流程是：
 * 失败 → 写 materialize_status=FAILED + 原因 → 抛 6032。</p>
 *
 * <h3>为什么重试要复用 layerId</h3>
 * <p>§8.6 明确「避免重复创建图层」。SPI-01 的 layerCode 全局唯一，重复注册会得到
 * 「图层编码重复」错误，且无法区分「本来就存在」与「刚才失败留下的」。
 * 因此重试时优先使用调用方传入的 layerId，其次使用方案上已记录的 materialize_layer_id。</p>
 *
 * <h3>为什么按 1000 条分批</h3>
 * <p>SPI-02 契约规定单次批量上限 1000 条（V1.2 §6.15.1）。一次方案可能有 5000 个图形，
 * 不分批会被适配器直接拒（6110）。分批后任一批失败都整体判失败：
 * 「部分要素已写入」不是可交付状态，重试会重复写入前几批，因此失败时把
 * 已写入批次数记进 note，供人工决定是否先清理图层再重试。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgSchemeMaterializer {

    private static final Logger log = LoggerFactory.getLogger(EmgSchemeMaterializer.class);

    /** SPI-02 单批上限 */
    private static final int BATCH_SIZE = 1000;

    /** 业务坐标系（§4.1） */
    private static final int SRID = 4490;

    /** 图层来源标记 */
    private static final String SOURCE_TAG = "emg";

    private final EmgLayerSpiAdapter layerSpiAdapter;
    private final EmgFeatureSpiAdapter featureSpiAdapter;
    private final EmgGeoJsonWktConverter wktConverter;
    private final EmgSchemeMapper schemeMapper;
    private final ObjectMapper objectMapper;

    /**
     * 构造物化器。
     *
     * @param layerSpiAdapter   SPI-01 图层适配器
     * @param featureSpiAdapter SPI-02 要素适配器
     * @param wktConverter      GeoJSON 转 WKT
     * @param schemeMapper      方案 Mapper（写物化状态）
     * @param objectMapper      JSON 解析器
     */
    public EmgSchemeMaterializer(EmgLayerSpiAdapter layerSpiAdapter, EmgFeatureSpiAdapter featureSpiAdapter,
                                 EmgGeoJsonWktConverter wktConverter, EmgSchemeMapper schemeMapper,
                                 ObjectMapper objectMapper) {
        this.layerSpiAdapter = layerSpiAdapter;
        this.featureSpiAdapter = featureSpiAdapter;
        this.wktConverter = wktConverter;
        this.schemeMapper = schemeMapper;
        this.objectMapper = objectMapper;
    }

    /**
     * 执行物化。
     *
     * @param scheme           方案
     * @param version          版本（含快照正文）
     * @param layerName        目标图层名称，可空（复用图层时不需要）
     * @param requestedLayerId 调用方指定的已有图层 ID，可空
     * @return 物化结果（图层 ID 与要素数）
     * @throws EmgBizException 快照不可解析抛 6114；SPI 失败抛 6032（并已写入 FAILED 状态）
     */
    public Result materialize(EmgScheme scheme, EmgSchemeVersion version, String layerName,
                              Long requestedLayerId) {
        JsonNode snapshot = readSnapshot(version);
        JsonNode plots = snapshot.get("plots");
        if (plots == null || !plots.isArray()) {
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "版本快照缺少图形数组");
        }
        Long layerId = requestedLayerId != null ? requestedLayerId : scheme.getMaterializeLayerId();
        if (layerId == null) {
            layerId = registerLayer(scheme, version, layerName);
        }
        List<FeatureDto> features = new ArrayList<>(plots.size());
        for (JsonNode plot : plots) {
            JsonNode geom = plot.get("geom");
            if (geom == null) {
                continue;
            }
            String wkt;
            try {
                wkt = wktConverter.toWkt(geom);
            } catch (EmgBizException e) {
                // 单条几何非法不应让整份物化失败：快照是历史产物，可能包含早期版本的几何，
                // 跳过并在日志记数，比整批回滚更符合「先保数据」的原则（§8.7）
                log.warn("快照图形几何非法，已跳过：plotId={}, cause={}",
                        plot.path("plotId").asText(null), e.resolveMessage());
                continue;
            }
            Map<String, Object> props = new LinkedHashMap<>();
            props.put("plotId", plot.path("plotId").asText(null));
            props.put("plotType", plot.path("plotType").asText(null));
            props.put("zindex", plot.path("zindex").asInt(100));
            props.put("schemeId", scheme.getSchemeId());
            props.put("versionNo", version.getVersionNo());
            features.add(new FeatureDto(plot.path("plotId").asText(null), wkt, props));
        }
        if (features.isEmpty()) {
            markStatus(scheme.getSchemeId(), EmgMaterializeStatus.SUCCESS, layerId, null);
            return new Result(layerId, 0);
        }
        int written = 0;
        int batches = 0;
        for (int from = 0; from < features.size(); from += BATCH_SIZE) {
            List<FeatureDto> chunk = features.subList(from, Math.min(from + BATCH_SIZE, features.size()));
            batches++;
            try {
                FeatureSaveResult result = featureSpiAdapter.batchSave(
                        new FeatureBatchCmd(layerId, SRID, List.copyOf(chunk)));
                int saved = result.getSavedCount() == null ? 0 : result.getSavedCount();
                written += saved;
                int failed = result.getFailedCount() == null ? 0 : result.getFailedCount();
                if (failed > 0) {
                    String note = "第 " + batches + " 批有 " + failed + " 条要素写入失败："
                            + String.join("；", result.getMessages());
                    markStatus(scheme.getSchemeId(), EmgMaterializeStatus.FAILED, layerId, note);
                    throw new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE,
                            "要素写入部分失败（已写入 " + written + " 条）：" + note);
                }
            } catch (EmgBizException e) {
                throw e;
            } catch (RuntimeException e) {
                String note = "第 " + batches + " 批要素写入异常（已写入 " + written + " 条）：" + e.getMessage();
                markStatus(scheme.getSchemeId(), EmgMaterializeStatus.FAILED, layerId, note);
                throw new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE, note, e);
            }
        }
        markStatus(scheme.getSchemeId(), EmgMaterializeStatus.SUCCESS, layerId, null);
        log.info("方案已物化：schemeId={}, layerId={}, features={}", scheme.getSchemeId(), layerId, written);
        return new Result(layerId, written);
    }

    /**
     * 注册平台图层。
     *
     * @param scheme    方案
     * @param version   版本
     * @param layerName 图层名称，可空
     * @return 图层 ID
     * @throws EmgBizException 注册失败抛 6032
     */
    private Long registerLayer(EmgScheme scheme, EmgSchemeVersion version, String layerName) {
        String name = layerName == null || layerName.isBlank()
                ? scheme.getSchemeName() + "（版本 " + version.getVersionNo() + "）" : layerName.trim();
        if (name.length() > 64) {
            name = name.substring(0, 64);
        }
        String layerCode = "emg_scheme_" + scheme.getSchemeNo() + "_v" + version.getVersionNo();
        Long layerId;
        try {
            layerId = layerSpiAdapter.registerLayer(new LayerRegisterCmd(layerCode, name,
                    GeometryType.GEOMETRYCOLLECTION, SRID, null, null, Boolean.FALSE, SOURCE_TAG));
        } catch (RuntimeException e) {
            markStatus(scheme.getSchemeId(), EmgMaterializeStatus.FAILED, null,
                    "图层注册异常：" + e.getMessage());
            throw new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE, "图层注册失败：" + e.getMessage(), e);
        }
        if (layerId == null) {
            markStatus(scheme.getSchemeId(), EmgMaterializeStatus.FAILED, null, "图层注册失败：平台不可用");
            throw new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE, "图层注册失败，请稍后重试");
        }
        // 注册成功即落库：后续要素写入失败时，重试直接复用这个图层（§8.6「避免重复创建图层」）
        markStatus(scheme.getSchemeId(), EmgMaterializeStatus.FAILED, layerId, "图层已注册，要素写入待重试");
        return layerId;
    }

    /**
     * 读取版本快照正文。
     *
     * @param version 版本
     * @return 快照 JSON
     */
    private JsonNode readSnapshot(EmgSchemeVersion version) {
        if (version == null || version.getSnapshotData() == null || version.getSnapshotData().isBlank()) {
            throw new EmgBizException(EmgErrorCode.DATA_NOT_VISIBLE, "版本快照缺失，无法物化");
        }
        try {
            return objectMapper.readTree(version.getSnapshotData());
        } catch (Exception e) {
            throw new EmgBizException(EmgErrorCode.SNAPSHOT_OR_TEMPLATE_FAILED, "版本快照解析失败", e);
        }
    }

    /**
     * 写入物化状态。
     *
     * @param schemeId 方案 ID
     * @param status   状态
     * @param layerId  图层 ID，可空
     * @param note     说明，可空
     */
    private void markStatus(Long schemeId, EmgMaterializeStatus status, Long layerId, String note) {
        try {
            EmgDataSourceContext.runOnSlave(() -> schemeMapper.updateMaterialize(schemeId, status.name(),
                    layerId, note, OffsetDateTime.now()));
        } catch (RuntimeException e) {
            log.error("物化状态回写失败：schemeId={}, status={}, cause={}", schemeId, status, e.getMessage());
        }
    }

    /**
     * 物化结果。
     *
     * @param layerId      平台图层 ID
     * @param featureCount 实际写入的要素数
     */
    public record Result(Long layerId, int featureCount) {
    }
}
