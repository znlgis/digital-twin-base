package com.ruoyi.emg.domain.vo;

import java.util.List;

/**
 * 方案检索分页出参（E708）。
 *
 * @param rows     当前页
 * @param total    总数
 * @param pageNum  页码
 * @param pageSize 每页条数
 * @author 项目实施组
 */
public record EmgSchemePageVo(List<EmgSchemeVo> rows, long total, int pageNum, int pageSize) {
}
