package com.ruoyi.gis.spatial.crs;

import java.util.ArrayList;
import java.util.List;

/**
 * 坐标系推断结果。
 *
 * <p>两种形态：</p>
 * <ul>
 *   <li><b>已确定</b>：某级策略命中，携带 EPSG、置信度、策略名与依据说明；</li>
 *   <li><b>待人工确认</b>：四级全失败，携带候选列表，{@code epsg} 为 0。</li>
 * </ul>
 *
 * <p>§4.5【坐标纪律】：<b>禁止静默使用默认坐标系</b>。调用方必须先看
 * {@link #isConfirmed()}；未确认时不得进入入库步骤。</p>
 *
 * @author 项目实施组
 */
public class CrsInferenceResult {

    /** 命中策略名；未命中为 null */
    private final String strategy;
    /** 置信度 */
    private final CrsConfidence confidence;
    /** 推断出的 EPSG；0 表示未确定 */
    private final int epsg;
    /** 依据说明 */
    private final String evidence;
    /** 候选列表（未确定时非空） */
    private final List<CrsCandidate> candidates;
    /** 是否需要人工确认 */
    private final boolean manualConfirm;

    private CrsInferenceResult(String strategy, CrsConfidence confidence, int epsg,
                               String evidence, List<CrsCandidate> candidates, boolean manualConfirm) {
        this.strategy = strategy;
        this.confidence = confidence;
        this.epsg = epsg;
        this.evidence = evidence;
        this.candidates = candidates == null ? new ArrayList<>() : candidates;
        this.manualConfirm = manualConfirm;
    }

    /**
     * 构造已确定的结果。
     *
     * @param strategy   策略名
     * @param confidence 置信度
     * @param epsg       EPSG 代码
     * @param evidence   依据说明
     * @return 推断结果
     */
    public static CrsInferenceResult confirmed(String strategy, CrsConfidence confidence,
                                               int epsg, String evidence) {
        return new CrsInferenceResult(strategy, confidence, epsg, evidence, null, false);
    }

    /**
     * 构造待人工确认的结果（四级全失败）。
     *
     * @param candidates 候选列表
     * @param evidence   失败原因说明
     * @return 推断结果
     */
    public static CrsInferenceResult manual(List<CrsCandidate> candidates, String evidence) {
        return new CrsInferenceResult(null, CrsConfidence.MANUAL, 0, evidence, candidates, true);
    }

    /** 是否已确定 */
    public boolean isConfirmed() {
        return epsg > 0 && !manualConfirm;
    }

    /**
     * 是否可直接采用。
     *
     * <p>只有 HIGH 置信度可直接采用；MEDIUM/LOW 虽已定出 EPSG，
     * 但按 §4.5 仍须用户确认（返回 false）。</p>
     *
     * @return true 表示可直接入库
     */
    public boolean isAutoApplicable() {
        return isConfirmed() && confidence != null && confidence.isTrusted();
    }

    public String getStrategy() {
        return strategy;
    }

    public CrsConfidence getConfidence() {
        return confidence;
    }

    public int getEpsg() {
        return epsg;
    }

    public String getEvidence() {
        return evidence;
    }

    public List<CrsCandidate> getCandidates() {
        return candidates;
    }

    public boolean isManualConfirm() {
        return manualConfirm;
    }

    @Override
    public String toString() {
        if (isConfirmed()) {
            return "CrsInferenceResult[EPSG:" + epsg + ", " + confidence
                    + ", " + strategy + ", " + evidence + "]";
        }
        return "CrsInferenceResult[MANUAL, " + evidence + ", candidates=" + candidates + "]";
    }
}
