package com.ruoyi.emg.domain.vo;

import java.time.OffsetDateTime;

/**
 * 图标出参（E502/E503/E504/E506）。
 *
 * <p>不返回 svgText：列表一页 200 个图标，每个带几 KB 的源码会让响应膨胀到 MB 级，
 * 而网格只显示缩略图。需要源码时前端调 E508 文件流（按 asset_id 或 SVG 文本返回），
 * 由浏览器按 Content-Type 缓存。</p>
 *
 * @param iconId       图标 ID
 * @param categoryId   分类 ID
 * @param categoryCode 分类编码
 * @param categoryName 分类名称
 * @param iconName     图标名称
 * @param iconCode     图标编码
 * @param assetId      平台资产 ID，可空
 * @param mimeType     MIME 类型
 * @param width        宽度
 * @param height       高度
 * @param keywords     关键词
 * @param scope        作用域
 * @param status       状态
 * @param useCount     被引用次数
 * @param createTime   创建时间
 * @author 项目实施组
 */
public record EmgIconVo(Long iconId, Long categoryId, String categoryCode, String categoryName,
                        String iconName, String iconCode, String assetId, String mimeType,
                        Integer width, Integer height, String keywords, String scope, String status,
                        Integer useCount, OffsetDateTime createTime) {
}
