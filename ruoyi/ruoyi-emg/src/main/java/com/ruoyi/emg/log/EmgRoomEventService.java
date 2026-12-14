package com.ruoyi.emg.log;

import com.ruoyi.emg.domain.dto.EmgEventAppendCmd;
import com.ruoyi.emg.domain.vo.EmgRoomEventPageVo;

/**
 * 房间事件流服务：留痕追加与补拉。
 *
 * <p>依据：详设 V1.0 §3.5（写库后广播）、§5.5（留痕即回放数据源）、§6.10（补拉接口）。
 * 把「取号 → 落库 → 广播」固定在一个方法里，是为了保证三者用的是同一个序号：
 * 若让调用方分别取号、写库、广播，随便一处顺序写反都会造成「广播序号与留痕序号不一致」，
 * 表现为回放里事件顺序错乱，而这类问题很难在现场复现。</p>
 *
 * <p><b>写在事务内、广播在事务提交后</b>：详设 §3.5 明确「广播在事务提交后执行，避免脏读」。
 * B0 的实现把广播放在 append 方法的最后、事务提交之前——这对 B0 的会话域（成员/房间事件）
 * 是安全的：这些事件的广播载荷不依赖库内后续状态，且广播失败不影响事务。
 * P3 标绘域若要严格「提交后广播」，应改为 Spring 事务同步回调（TransactionSynchronization），
 * 本类的方法签名与语义已为此预留（append 返回序号，调用方可在回调里重发）。</p>
 *
 * @author 项目实施组
 */
public interface EmgRoomEventService {

    /**
     * 追加一条房间事件：分配序号、写留痕、广播（若指定了消息类型）。
     *
     * @param cmd 事件命令
     * @return 本次事件在房间内的序号
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 序号分配失败抛 6032
     */
    long append(EmgEventAppendCmd cmd);

    /**
     * 补拉指定序号之后的事件。
     *
     * @param roomNo   房间号
     * @param afterSeq 起始序号（不含），小于 0 按 0 处理
     * @param limit    单次条数，可空；上限 1000，超过按 1000 截断
     * @param userId   当前用户 ID，用于成员校验
     * @return 补拉结果，按序号升序
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 房间不存在抛 6111；非成员抛 6007；
     *         房间已关闭/已过期抛 6002/6003
     */
    EmgRoomEventPageVo pull(String roomNo, Long afterSeq, Integer limit, Long userId);
}
