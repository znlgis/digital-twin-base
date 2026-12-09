package com.ruoyi.gis.spatial.crs;

import com.ruoyi.gis.spatial.model.SpatialLayer;
import org.geotools.api.referencing.crs.CoordinateReferenceSystem;
import org.geotools.referencing.CRS;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 一级策略：.prj 文件解析（置信度 HIGH）。
 *
 * <p>依据：详细设计 §4.5 表 4-4 一级。.prj 是数据生产工具写出的权威声明，
 * 最可信。策略：</p>
 * <ol>
 *   <li>用 GeoTools 解析 WKT 得到 CRS 对象；</li>
 *   <li>尝试提取 AUTHORITY 码（EPSG）；</li>
 *   <li>AUTHORITY 缺失时用 {@code CRS.lookupEpsgCode} 按参数匹配。</li>
 * </ol>
 *
 * <p><b>注意</b>：.prj 声明可能与被误标的实际坐标不一致（数据被错误定义过坐标系），
 * 因此本策略只给出 HIGH 置信度的"声明值"，而 {@link CrsInferenceService}
 * 会再做一次声明值与坐标范围的交叉校验，矛盾时降级为需人工确认。</p>
 *
 * @author 项目实施组
 */
@Component
@Order(1)
public class PrjStrategy implements CrsStrategy {

    private static final Logger log = LoggerFactory.getLogger(PrjStrategy.class);

    @Override
    public String name() {
        return "PRJ";
    }

    @Override
    public CrsInferenceResult tryInfer(SpatialLayer layer, String prjWkt) {
        if (prjWkt == null || prjWkt.isBlank()) {
            return null;
        }
        try {
            CoordinateReferenceSystem crs = CRS.parseWKT(prjWkt);
            // 1) 直接取 AUTHORITY 码
            Integer code = extractAuthority(crs);
            // 2) AUTHORITY 缺失时按参数匹配 EPSG
            if (code == null) {
                code = CRS.lookupEpsgCode(crs, false);
            }
            if (code == null || code <= 0) {
                log.debug(".prj 无法映射到 EPSG：{}", crs.getName().getCode());
                return null;
            }
            String crsName = crs.getName().getCode();
            return CrsInferenceResult.confirmed("PRJ", CrsConfidence.HIGH, code,
                    ".prj 声明 " + crsName + "（EPSG:" + code + "）");
        } catch (Exception e) {
            // .prj 损坏或非标准 WKT：不中断推断链，交由后续策略
            log.warn(".prj 解析失败，转入下一级策略：{}", e.getMessage());
            return null;
        }
    }

    /**
     * 从 CRS 的标识符中提取 EPSG 码。
     *
     * @param crs CRS 对象
     * @return EPSG 码，取不到返回 null
     */
    private Integer extractAuthority(CoordinateReferenceSystem crs) {
        try {
            var identifiers = crs.getIdentifiers();
            if (identifiers != null) {
                for (var id : identifiers) {
                    String codeSpace = id.getCodeSpace();
                    if (codeSpace != null && "EPSG".equalsIgnoreCase(codeSpace)) {
                        return Integer.parseInt(id.getCode());
                    }
                }
            }
        } catch (Exception ignored) {
            // 继续尝试 lookupEpsgCode
        }
        return null;
    }
}
