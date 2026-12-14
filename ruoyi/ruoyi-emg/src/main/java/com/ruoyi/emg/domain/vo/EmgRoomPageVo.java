package com.ruoyi.emg.domain.vo;

import java.util.List;

/**
 * 房间分页结果（API-E107）。
 *
 * <p>字段名对齐详设 §6.1 的分页约定（rows/total/pageNum/pageSize），
 * 而不是 PageHelper 的 PageInfo：本模块不用 PageHelper（平台方言配置为 mysql，
 * 在 PostgreSQL 上会生成 MySQL 方言 SQL），分页由 mapper 手写 limit/offset 完成。</p>
 *
 * @param rows     当前页数据
 * @param total    总条数
 * @param pageNum  页码，从 1 开始
 * @param pageSize 每页条数
 *
 * @author 项目实施组
 */
public record EmgRoomPageVo(List<EmgRoomRowVo> rows, long total, int pageNum, int pageSize) {
}
