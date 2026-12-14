package com.ruoyi.emg.domain.vo;

import java.util.UUID;

/**
 * 图形写入结果（API-E302/E303 出参）。
 *
 * <p>同时返回 seq 与 versionNo：seq 让前端判断「我的这次操作在事件流中的位置」，
 * 用于丢弃早于该序号的广播；versionNo 是下一次修改的乐观锁凭据。两者缺一，
 * 前端都得再发一次查询才能继续编辑（表 6-10 对 E302/E303 分别只列了其中一个，
 * 这里合并返回，避免两次往返）。</p>
 *
 * @param plotId    图形 UUID
 * @param versionNo 写入后的版本号
 * @param seq       本次操作在房间事件流中的序号
 *
 * @author 项目实施组
 */
public record EmgPlotWriteVo(UUID plotId, Integer versionNo, long seq) {
}
