package com.ruoyi.emg.collab.ws;

import java.util.Map;

/**
 * 房间状态快照提供者（ROOM_STATE 载荷）。
 *
 * <p>依据：详设 V1.0 §3.3 代码 3-3 的 ROOM_STATE 消息体示例——status、plotCount、
 * onlineCount、maxSeq、perm、members。连接建立后立即下发，客户端据此补齐缺口。</p>
 *
 * <p><b>为什么抽接口</b>：状态快照要读房间、成员、在线集合与序号四类数据，
 * 处理器只该关心「连上后发什么」。抽成接口后，处理器单测可以用一个 Map 桩，
 * 不必把四个组件全部 mock 一遍。</p>
 *
 * @author 项目实施组
 */
public interface EmgRoomStateProvider {

    /**
     * 生成房间状态载荷。
     *
     * @param roomNo 房间号
     * @param userId 当前连接用户
     * @return 载荷；房间不存在或用户不是成员时返回 null
     */
    Map<String, Object> snapshot(String roomNo, Long userId);
}
