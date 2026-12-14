package com.ruoyi.emg.collab;

import com.ruoyi.emg.domain.enums.EmgWsMessageType;

import java.util.Map;
import java.util.Set;

/**
 * 房间广播出口（业务侧唯一发消息的地方）。
 *
 * <p>依据：详设 V1.0 §3.3/§3.5——「每次写操作先在数据库落库，再自增序号，再广播；
 * 广播失败不回滚业务数据，由补拉机制兜底」。因此广播器只负责「发」，不负责「存」；
 * 留痕与序号的分配由 service 在事务内完成，广播在事务提交后调用。</p>
 *
 * <p><b>为什么抽成接口</b>：B0 的实现是进程内 WebSocket；独立部署（§4.7）时业务进程与
 * 平台进程分离，广播可能改为经消息总线转发。接口隔离后，service 不感知传输方式。</p>
 *
 * <p><b>为什么返回 boolean 而不是抛异常</b>：广播失败不能影响主流程（§3.5），
 * 返回 false 让调用方决定是否记录一次指标；若声明成抛异常，调用方就必须包 try/catch，
 * 久而久之会有人忘记包。</p>
 *
 * <h3>为什么有「带受众」的重载</h3>
 * 图形级权限（DEPT/CUSTOM）要求「其他部门的席位在消息里也不应看到该图形」（ACB-08），
 * 而房间级广播会把载荷发给所有在线席位。带受众的重载让投递范围收窄到有权查看的用户，
 * 事件仍然只经 append 的广播出口出去（不绕过唯一入口）。
 * 受众为 {@code null} 表示无需过滤（全员），空集表示无人可投——两种语义必须区分，
 * 否则 PUBLIC 图形会被当成「没人能看」而停止广播。</p>
 *
 * @author 项目实施组
 */
public interface EmgRoomBroadcaster {

    /**
     * 向房间内所有席位广播一条消息。
     *
     * @param roomNo  房间号
     * @param type    消息类型
     * @param seq     该消息在房间事件流中的序号（由 service 分配，保证与留痕一致）
     * @param from    来源标识（服务端为 system，用户操作填用户 ID）
     * @param payload 载荷
     * @return 至少送达一个席位返回 true；无在线席位或发送失败返回 false
     */
    boolean broadcast(String roomNo, EmgWsMessageType type, long seq, String from, Map<String, Object> payload);

    /**
     * 向房间内指定受众广播一条消息。
     *
     * <p>声明为抽象方法而不是 default 退回全员广播：退回全员会把受限图形的载荷
     * 发给无权查看的席位，且编译期不会提示——这是安全问题，必须让每个实现显式表态。</p>
     *
     * @param roomNo         房间号
     * @param type           消息类型
     * @param seq            序号
     * @param from           来源标识
     * @param payload        载荷
     * @param audienceUserIds 可见用户 ID 集合；null 表示全员，空集表示无人可投
     * @return 至少送达一个席位返回 true
     */
    boolean broadcast(String roomNo, EmgWsMessageType type, long seq, String from, Map<String, Object> payload,
                      Set<Long> audienceUserIds);
}