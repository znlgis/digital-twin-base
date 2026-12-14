package com.ruoyi.emg.domain.vo;

import java.util.List;

/**
 * 留痕统计结果（API-E806 出参）。
 *
 * <p>依据：业务方案 §5.4「导出文件附带行数与最大 seq 校验值」——统计接口同样返回
 * total 与 maxSeq，导出前后各取一次即可核对「导出期间没有新增留痕」。
 * minSeq 用于快速定位回放起点。</p>
 *
 * @param total      留痕总条数（按时间范围过滤后）
 * @param minSeq     最小序号，无数据为 0
 * @param maxSeq     最大序号，无数据为 0
 * @param byOpType   按操作类型分组
 * @param byOperator 按操作人分组
 *
 * @author 项目实施组
 */
public record EmgPlotLogStatVo(long total, long minSeq, long maxSeq, List<EmgPlotLogStatItemVo> byOpType,
                               List<EmgPlotLogStatItemVo> byOperator) {
}
