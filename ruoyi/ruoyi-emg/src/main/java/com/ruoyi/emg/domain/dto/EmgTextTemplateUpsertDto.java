package com.ruoyi.emg.domain.dto;

/**
 * 文本模板新增/更新入参（E606 的「新增或更新」）。
 *
 * <p>id 为空表示新增、非空表示更新：详设表 6-13 把 E606 定义为「新增或更新文本模板」，
 * 用一个端点而不是 POST/PUT 两个，是因为模板编辑页保存时不一定知道自己有没有 id
 * （从模板库复制后再保存），拆成两个端点会让前端多一次分支判断。</p>
 *
 * @param textTplId  模板 ID，可空（空=新增）
 * @param tplName    模板名称
 * @param textType   TITLE/NOTE/LABEL/MAPNAME
 * @param fontFamily 字体，可空（取默认）
 * @param fontSize   字号 8—72，可空
 * @param fontColor  字体颜色，可空
 * @param borderStyle 边框 SOLID/DASHED/NONE，可空
 * @param bgColor    背景颜色，可空
 * @param bgAlpha    背景透明度 0—100，可空
 * @param align      对齐 LEFT/CENTER/RIGHT，可空
 * @param status     ON/OFF，可空
 * @author 项目实施组
 */
public record EmgTextTemplateUpsertDto(Long textTplId, String tplName, String textType,
                                       String fontFamily, Integer fontSize, String fontColor,
                                       String borderStyle, String bgColor, Integer bgAlpha,
                                       String align, String status) {
}
