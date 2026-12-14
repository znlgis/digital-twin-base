package com.ruoyi.emg.domain.vo;

import java.util.List;

/**
 * 动作库分页出参（E401）。
 *
 * @param rows     当前页
 * @param total    总数
 * @param pageNum  页码
 * @param pageSize 每页条数
 * @author 项目实施组
 */
public record EmgActionPageVo(List<EmgActionVo> rows, long total, int pageNum, int pageSize) {
}
