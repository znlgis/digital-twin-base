package com.ruoyi.emg.collab.ws;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgMemberStatus;
import com.ruoyi.emg.domain.enums.EmgRoomStatus;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.security.EmgLoginIdentity;
import com.ruoyi.emg.security.EmgTokenAuthenticator;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

/**
 * 握手校验器：令牌、成员、房间状态三项校验。
 *
 * <p>依据：详设 V1.0 §3.3 表 3-3——「握手阶段携带令牌与 lastSeq，服务端在握手拦截器内
 * 完成鉴权、成员校验与房间状态校验，任一项失败以 HTTP 状态码拒绝升级，不建立连接」。</p>
 *
 * <h3>校验顺序为什么是这样</h3>
 * <ol>
 *   <li><b>令牌</b>（401/6101）：不认识的人不给任何房间信息，避免探测房间是否存在；</li>
 *   <li><b>房间存在与状态</b>（6111/6002/6003）：已关闭/已过期的房间必须拒绝升级
 *       （§8.1「连接被拒绝」是房间关闭的副作用之一）；</li>
 *   <li><b>成员</b>（6007/6009）：不在房间里的人不许连，被移除的人单独给 6009；</li>
 *   <li><b>clientId 与 lastSeq</b>（6101）：纯参数校验，放最后，避免无效参数先泄露房间状态。</li>
 * </ol>
 *
 * <h3>lastSeq 大于服务端最大序号怎么办</h3>
 * 不拒绝：客户端可能來自上一次连接（Redis 丢序号后服务端回退）或伪造值。
 * 拒绝会让人「换台设备就再也连不上」，而放行后的下一条 ROOM_STATE 会带上真实 maxSeq，
 * 前端按 §7.3 的规则自行重置。这条取舍写在这里，避免后来者把它当漏洞改掉。</p>
 *
 * <p><b>VIEW 权限允许连接</b>：只读席位也要看实时画面与成员变化，
 * 写操作由服务层按权限拒绝（6008），不必在连接层一刀切。</p>
 *
 * <p><b>数据源</b>：握手阶段不在 Controller 内，本类在入口层声明 slave，
 * 保证房间与成员查询落在业务库（理由见 {@code EmgRoomServiceImpl} 类注释）。</p>
 *
 * @author 项目实施组
 */
@Component
@DataSource(DataSourceType.SLAVE)
public class EmgRoomHandshakeValidator {

    private final EmgTokenAuthenticator tokenAuthenticator;
    private final EmgRoomLookup roomLookup;

    /**
     * 构造校验器。
     *
     * @param tokenAuthenticator 令牌认证端口
     * @param roomLookup         房间读取原语
     */
    public EmgRoomHandshakeValidator(EmgTokenAuthenticator tokenAuthenticator, EmgRoomLookup roomLookup) {
        this.tokenAuthenticator = tokenAuthenticator;
        this.roomLookup = roomLookup;
    }

    /**
     * 执行握手校验。
     *
     * @param roomNo  路径中的房间号
     * @param token   查询参数 token，可空
     * @param clientId 查询参数 clientId，可空
     * @param lastSeq  查询参数 lastSeq，可空按 0 处理
     * @param request 原始请求
     * @return 校验结果
     */
    public EmgHandshakeResult validate(String roomNo, String token, String clientId, String lastSeq,
                                       HttpServletRequest request) {
        if (roomNo == null || roomNo.isBlank()) {
            return EmgHandshakeResult.reject(404, EmgErrorCode.ROOM_NOT_FOUND, "房间号不能为空");
        }
        EmgLoginIdentity identity = tokenAuthenticator.authenticate(token, request);
        if (identity == null) {
            return EmgHandshakeResult.reject(401, EmgErrorCode.TRANSPORT_PARAM_INVALID, "令牌无效或已过期");
        }
        EmgRoom room = roomLookup.findRoom(roomNo);
        if (room == null) {
            return EmgHandshakeResult.reject(404, EmgErrorCode.ROOM_NOT_FOUND, "房间不存在");
        }
        EmgRoomStatus status = EmgRoomStatus.fromCode(room.getStatus()).orElse(EmgRoomStatus.CLOSED);
        if (status == EmgRoomStatus.CLOSED) {
            return EmgHandshakeResult.reject(403, EmgErrorCode.ROOM_CLOSED, "房间已关闭");
        }
        if (status == EmgRoomStatus.EXPIRED) {
            return EmgHandshakeResult.reject(403, EmgErrorCode.ROOM_EXPIRED, "房间已过期");
        }
        EmgRoomMember member = roomLookup.findMember(room.getRoomId(), identity.userId());
        if (member == null) {
            return EmgHandshakeResult.reject(403, EmgErrorCode.NOT_ROOM_MEMBER, "你不在该房间中");
        }
        if (EmgMemberStatus.REMOVED.name().equals(member.getStatus())) {
            return EmgHandshakeResult.reject(403, EmgErrorCode.MEMBER_REMOVED, "你已被移出该房间");
        }
        if (EmgMemberStatus.QUIT.name().equals(member.getStatus())) {
            return EmgHandshakeResult.reject(403, EmgErrorCode.NOT_ROOM_MEMBER, "你已退出该房间");
        }
        if (clientId == null || clientId.isBlank()) {
            return EmgHandshakeResult.reject(400, EmgErrorCode.TRANSPORT_PARAM_INVALID, "clientId 不能为空");
        }
        long parsedLastSeq = parseLastSeq(lastSeq);
        return EmgHandshakeResult.accept(identity, clientId, parsedLastSeq);
    }

    /**
     * 解析 lastSeq，非法值按 0 处理。
     *
     * <p>不因非法 lastSeq 拒绝连接：它是「客户端进度」而不是身份信息，
     * 按 0 处理等价于要求客户端从补拉起点重新同步，比断开更友好。</p>
     *
     * @param raw 原始值
     * @return 非负序号
     */
    private long parseLastSeq(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0L;
        }
        try {
            return Math.max(0L, Long.parseLong(raw.trim()));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
