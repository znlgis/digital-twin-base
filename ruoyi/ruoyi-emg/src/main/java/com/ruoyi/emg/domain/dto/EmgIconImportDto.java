package com.ruoyi.emg.domain.dto;

import java.util.List;

/**
 * 图标批量导入入参（E507）。
 *
 * <p>为什么是 JSON 清单而不是压缩包：详设 §5.8 写的是「上传压缩包，按目录结构映射分类」，
 * 但压缩包解析需要额外的解压库与路径穿越防护（Zip Slip），而本批的写权限只有
 * ruoyi-emg 模块、不允许引入新依赖。JSON 清单保留「按分类编码映射」的核心语义
 * （每项带 categoryCode），前端在浏览器侧解包后逐项提交即可。差异记录在交付说明里。</p>
 *
 * @param items 导入项，1—100 条
 * @author 项目实施组
 */
public record EmgIconImportDto(List<EmgIconImportItem> items) {

    /**
     * 单个导入项。
     *
     * @param iconName     图标名称
     * @param iconCode     图标编码
     * @param categoryCode 分类编码（映射到分类树）
     * @param svgText      SVG 源码，与 pngBase64 二选一
     * @param pngBase64    PNG 的 Base64 内容，与 svgText 二选一
     * @param keywords     检索关键词，可空
     * @author 项目实施组
     */
    public record EmgIconImportItem(String iconName, String iconCode, String categoryCode,
                                    String svgText, String pngBase64, String keywords) {
    }
}
