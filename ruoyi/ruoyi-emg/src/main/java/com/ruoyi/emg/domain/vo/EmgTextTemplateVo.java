package com.ruoyi.emg.domain.vo;

/**
 * 文本模板出参（E605/E606）。
 *
 * @param textTplId  模板 ID
 * @param tplName    模板名称
 * @param textType   文本类型
 * @param fontFamily 字体
 * @param fontSize   字号
 * @param fontColor  字体颜色
 * @param borderStyle 边框样式
 * @param bgColor    背景颜色
 * @param bgAlpha    背景透明度 0—100
 * @param align      对齐方式
 * @param scope      作用域
 * @param status     状态
 * @author 项目实施组
 */
public record EmgTextTemplateVo(Long textTplId, String tplName, String textType, String fontFamily,
                                Integer fontSize, String fontColor, String borderStyle, String bgColor,
                                Integer bgAlpha, String align, String scope, String status) {
}
