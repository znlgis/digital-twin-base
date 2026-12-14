package com.ruoyi.emg.domain.vo;

import java.util.List;

/**
 * 图标分页出参（E502/E506）。
 *
 * @param rows     当前页
 * @param total    总数
 * @param pageNum  页码
 * @param pageSize 每页条数
 * @author 项目实施组
 */
public record EmgIconPageVo(List<EmgIconVo> rows, long total, int pageNum, int pageSize) {
}
