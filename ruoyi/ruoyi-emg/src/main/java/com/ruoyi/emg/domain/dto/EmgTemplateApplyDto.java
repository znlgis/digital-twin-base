package com.ruoyi.emg.domain.dto;

/**
 * 模板应用到房间入参（E609）。
 *
 * <p>roomNo 与 templateId 都是必填：应用是「把模板的图元清单落进指定房间」，
 * 没有房间就没有落点，没有模板就没有清单。重复应用靠确定性 plotId 幂等（见应用实现）。</p>
 *
 * @param roomNo     目标房间号
 * @param templateId 模板 ID
 * @author 项目实施组
 */
public record EmgTemplateApplyDto(String roomNo, Long templateId) {
}
