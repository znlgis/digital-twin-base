package com.ruoyi.emg.domain.vo;

import java.util.List;

/**
 * 卡片模板分页出参（E607）。
 *
 * @param rows     当前页
 * @param total    总数
 * @param pageNum  页码
 * @param pageSize 每页条数
 * @author 项目实施组
 */
public record EmgCardTemplatePageVo(List<EmgCardTemplateVo> rows, long total, int pageNum, int pageSize) {
}
