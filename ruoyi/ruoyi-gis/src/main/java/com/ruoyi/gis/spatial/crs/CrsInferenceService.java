package com.ruoyi.gis.spatial.crs;

import com.ruoyi.gis.spatial.model.SpatialLayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 坐标系推断服务。
 *
 * <p>依据：详细设计 §4.5（坐标系识别与推断）。四级策略按序执行，前一级成功即停止；
 * 全部失败返回候选列表要求用户确认。</p>
 *
 * <h3>【坐标纪律】</h3>
 * <b>禁止"猜不出来就用 4490"的兜底逻辑。</b>坐标系错误属于不可逆污染：
 * 入库后再改需要重建表并重投影全部要素，代价远高于让用户点一次确认。
 * 因此本服务：</p>
 * <ul>
 *   <li>四级全失败 → 返回 {@link CrsInferenceResult#manual}，模型必须让用户选择；</li>
 *   <li>中/低置信度结果虽然能定出 EPSG，但 {@code isAutoApplicable()} 为 false，
 *       仍须用户确认；</li>
 *   <li>额外做 <b>声明值与坐标范围的交叉校验</b>：.prj 声明 4326 但坐标是百万级，
 *       说明数据被错误定义过，此时降级为待确认并给出警告。</li>
 * </ul>
 *
 * @author 项目实施组
 */
@Service
public class CrsInferenceService {

    private static final Logger log = LoggerFactory.getLogger(CrsInferenceService.class);

    private final List<CrsStrategy> strategies;
    private final CoordinateRangeStrategy rangeStrategy;

    public CrsInferenceService(List<CrsStrategy> strategies, CoordinateRangeStrategy rangeStrategy) {
        // 按 @Order 排序，保证 PRJ(1) → HEADER(2) → COORD_RANGE(3) → FIELD_NAMING(4)
        this.strategies = new ArrayList<>(strategies);
        this.strategies.sort(Comparator.comparingInt(s -> orderOf(s)));
        this.rangeStrategy = rangeStrategy;
        log.info("坐标系推断策略链：{}", this.strategies.stream().map(CrsStrategy::name).toList());
    }

    /**
     * 读取策略顺序（@Order 值；无注解排最后）。
     *
     * @param strategy 策略
     * @return 顺序值
     */
    private int orderOf(CrsStrategy strategy) {
        var order = strategy.getClass().getAnnotation(org.springframework.core.annotation.Order.class);
        return order == null ? Integer.MAX_VALUE : order.value();
    }

    /**
     * 推断图层坐标系。
     *
     * @param layer  已读取的图层
     * @param prjWkt .prj 内容，可为 null
     * @return 推断结果；未确定时携带候选列表
     */
    public CrsInferenceResult infer(SpatialLayer layer, String prjWkt) {
        if (layer == null) {
            return CrsInferenceResult.manual(List.of(), "图层数据为空，无法推断坐标系");
        }
        for (CrsStrategy strategy : strategies) {
            CrsInferenceResult result;
            try {
                result = strategy.tryInfer(layer, prjWkt);
            } catch (RuntimeException e) {
                // 单级策略异常不得中断整条链
                log.warn("坐标系推断策略 {} 异常，跳过：{}", strategy.name(), e.getMessage());
                continue;
            }
            if (result == null) {
                continue;
            }
            log.info("坐标系推断命中 {}：{}", strategy.name(), result);
            return crossCheck(layer, result);
        }
        // 四级全失败：给候选，等用户确认
        CrsInferenceResult manual = CrsInferenceResult.manual(
                rangeStrategy.candidates(layer),
                "四级策略均未命中（无 .prj、坐标不落在已知区间、无命名线索），请从候选列表选择");
        log.warn("坐标系推断未命中：{}", manual);
        return manual;
    }

    /**
     * 声明值与坐标范围交叉校验。
     *
     * <p>典型脏数据：数据实际是 3857（百万级坐标），但 .prj 被错误写成 4326。
     * 此时 .prj 策略给出 HIGH 置信度，若不校验会直接按 4326 入库造成巨大偏移。</p>
     *
     * @param layer   图层
     * @param claimed 策略给出的结果
     * @return 校验后的结果（矛盾时降级为待确认）
     */
    private CrsInferenceResult crossCheck(SpatialLayer layer, CrsInferenceResult claimed) {
        if (!claimed.isConfirmed() || claimed.getConfidence() != CrsConfidence.HIGH) {
            return claimed;
        }
        int epsg = claimed.getEpsg();
        CrsInferenceResult byRange = rangeStrategy.tryInfer(layer, null);
        boolean geographicClaim = (epsg == 4490 || epsg == 4326);
        if (byRange == null) {
            // 坐标范围不在任何已知区间：无法交叉验证，保留声明值但降级
            return CrsInferenceResult.confirmed(claimed.getStrategy(), CrsConfidence.MEDIUM, epsg,
                    claimed.getEvidence() + "；坐标范围无法交叉验证，需人工确认");
        }
        boolean rangeGeographic = byRange.getEpsg() == 4490;
        if (geographicClaim != rangeGeographic) {
            // 声明与范围矛盾：不信任声明，降级为待确认
            String detail = String.format(
                    "声明的 EPSG:%d 与坐标范围（判为 EPSG:%d）矛盾，数据可能被错误定义过坐标系，"
                            + "请人工确认", epsg, byRange.getEpsg());
            log.warn("坐标系交叉校验失败：{}", detail);
            List<CrsCandidate> candidates = new ArrayList<>();
            candidates.add(new CrsCandidate(epsg, "按 .prj 声明", claimed.getEvidence()));
            candidates.add(new CrsCandidate(byRange.getEpsg(), "按坐标范围", byRange.getEvidence()));
            return CrsInferenceResult.manual(candidates, detail);
        }
        // 一致：声明可信
        return claimed;
    }
}
