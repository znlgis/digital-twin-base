package com.ruoyi.emg.domain.vo;

import java.util.List;

/**
 * 文本模板分页出参（E605）。
 *
 * @param rows     当前页
 * @param total    总数
 * @param pageNum  页码
 * @param pageSize 每页条数
 * @author 项目实施组
 */
public record EmgTextTemplatePageVo(List<EmgTextTemplateVo> rows, long total, int pageNum, int pageSize) {
}
