package com.ruoyi.gis.spatial.crs;

import com.ruoyi.gis.spatial.model.SpatialLayer;

/**
 * 坐标系推断策略。
 *
 * <p>依据：详细设计 §4.5 表 4-4。四级策略按顺序执行，前一级成功即停止。
 * 新增策略只需实现本接口并注册为 Spring Bean，不改推断主流程。</p>
 *
 * @author 项目实施组
 */
public interface CrsStrategy {

    /**
     * 策略名（用于日志与结果说明）。
     *
     * @return 策略名
     */
    String name();

    /**
     * 尝试推断。
     *
     * @param layer  已读取的图层（含 bbox、字段、要素几何坐标）
     * @param prjWkt .prj 文件内容，可能为 null
     * @return 命中时返回结果，未命中返回 null
     */
    CrsInferenceResult tryInfer(SpatialLayer layer, String prjWkt);
}
