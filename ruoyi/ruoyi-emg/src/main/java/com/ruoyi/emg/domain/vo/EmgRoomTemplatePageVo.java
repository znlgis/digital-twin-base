package com.ruoyi.emg.domain.vo;

import java.util.List;

/**
 * 事件模板分页出参（E601）。
 *
 * @param rows     当前页
 * @param total    总数
 * @param pageNum  页码
 * @param pageSize 每页条数
 * @author 项目实施组
 */
public record EmgRoomTemplatePageVo(List<EmgRoomTemplateVo> rows, long total, int pageNum, int pageSize) {
}
