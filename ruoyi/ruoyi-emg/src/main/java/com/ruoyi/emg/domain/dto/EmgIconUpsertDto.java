package com.ruoyi.emg.domain.dto;

/**
 * 图标元数据更新入参（E504）。
 *
 * <p>刻意不含文件内容：替换图标文件会改变已落图图标的视觉表现，
 * 必须走「新建图标 + 迁移引用」（业务方案 §5.8「统一视觉样式」），
 * 因此本 DTO 只能改名称、编码、分类、关键词、宽高与状态。</p>
 *
 * @param iconName  图标名称
 * @param iconCode  图标编码
 * @param categoryId 分类 ID
 * @param keywords  检索关键词，可空
 * @param width     宽度像素，可空
 * @param height    高度像素，可空
 * @param status    ON/OFF，可空
 * @author 项目实施组
 */
public record EmgIconUpsertDto(String iconName, String iconCode, Long categoryId, String keywords,
                               Integer width, Integer height, String status) {
}
