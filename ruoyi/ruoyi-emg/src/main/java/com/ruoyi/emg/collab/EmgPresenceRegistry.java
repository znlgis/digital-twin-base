package com.ruoyi.emg.collab;

import com.ruoyi.emg.domain.vo.EmgCursorVo;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 房间在线席位与游标注册表。
 *
 * <p>依据：详设 V1.0 §3.4 表 3-4 的 {@code emg:room:{roomNo}:online}（在线集合）与
 * {@code emg:room:{roomNo}:cursor}（游标 Hash）。B0 先落进程内实现，接口形态与 Redis 版本一致，
 * P5 换成 Redis 实现时调用点不动。</p>
 *
 * <h3>为什么游标不落库</h3>
 * 游标是协同感知数据，变化频率等于鼠标移动频率（每秒几十次），落库会把写放大到不可接受。
 * 详设 §14.6 术语也明确「游标不写留痕」。丢失的代价只是别人的光标短暂不动。</p>
 *
 * <h3>为什么在线人数以注册表为准</h3>
 * 库里的 online 列是冷备（断连时可能来不及更新），在线集合由连接生命周期维护，
 * 二者冲突时以集合为准（详设 §6.4 明确要求合并后返回）。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgPresenceRegistry {

    /** 单房间在线席位上界，与详设 §3.3 表 3-3「单连接上限 单房间 50 条」一致 */
    public static final int MAX_SESSIONS_PER_ROOM = 50;

    /** roomNo -> 在线 userId 集合 */
    private final Map<String, Set<Long>> online = new ConcurrentHashMap<>();

    /** roomNo -> (userId -> 游标) */
    private final Map<String, Map<Long, CursorState>> cursors = new ConcurrentHashMap<>();

    private final Clock clock;

    /**
     * Spring 装配用构造：系统 UTC 时钟。
     */
    public EmgPresenceRegistry() {
        this(Clock.systemUTC());
    }

    /**
     * 测试用构造。
     *
     * @param clock 时钟
     */
    public EmgPresenceRegistry(Clock clock) {
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    /**
     * 标记席位上线。
     *
     * @param roomNo 房间号
     * @param userId 用户 ID
     */
    public void online(String roomNo, Long userId) {
        if (roomNo == null || userId == null) {
            return;
        }
        online.computeIfAbsent(roomNo, k -> ConcurrentHashMap.newKeySet()).add(userId);
    }

    /**
     * 标记席位离线。
     *
     * @param roomNo 房间号
     * @param userId 用户 ID
     */
    public void offline(String roomNo, Long userId) {
        if (roomNo == null || userId == null) {
            return;
        }
        Set<Long> users = online.get(roomNo);
        if (users != null) {
            users.remove(userId);
            if (users.isEmpty()) {
                online.remove(roomNo);
            }
        }
        Map<Long, CursorState> roomCursors = cursors.get(roomNo);
        if (roomCursors != null) {
            roomCursors.remove(userId);
            if (roomCursors.isEmpty()) {
                cursors.remove(roomNo);
            }
        }
    }

    /**
     * 判断席位是否在线。
     *
     * @param roomNo 房间号
     * @param userId 用户 ID
     * @return 在线返回 true
     */
    public boolean isOnline(String roomNo, Long userId) {
        Set<Long> users = online.get(roomNo);
        return users != null && users.contains(userId);
    }

    /**
     * 在线人数。
     *
     * @param roomNo 房间号
     * @return 在线人数
     */
    public int onlineCount(String roomNo) {
        Set<Long> users = online.get(roomNo);
        return users == null ? 0 : users.size();
    }

    /**
     * 更新席位游标。
     *
     * @param roomNo   房间号
     * @param userId   用户 ID
     * @param userName 用户姓名
     * @param x        经度（4490 X）
     * @param y        纬度（4490 Y）
     */
    public void updateCursor(String roomNo, Long userId, String userName, double x, double y) {
        if (roomNo == null || userId == null) {
            return;
        }
        cursors.computeIfAbsent(roomNo, k -> new ConcurrentHashMap<>())
                .put(userId, new CursorState(userName, x, y, OffsetDateTime.now(clock)));
    }

    /**
     * 读取房间内全部游标，按更新时间倒序（最近活跃的席位排前面）。
     *
     * @param roomNo 房间号
     * @return 游标列表，无数据返回空集合
     */
    public List<EmgCursorVo> cursors(String roomNo) {
        Map<Long, CursorState> roomCursors = cursors.get(roomNo);
        if (roomCursors == null || roomCursors.isEmpty()) {
            return List.of();
        }
        List<EmgCursorVo> result = new ArrayList<>(roomCursors.size());
        roomCursors.forEach((userId, state) -> result.add(new EmgCursorVo(
                userId, state.userName, state.x, state.y, state.updatedAt)));
        result.sort(Comparator.comparing(EmgCursorVo::updatedAt).reversed());
        return result;
    }

    /**
     * 房间关闭时清理全部实时态。
     *
     * @param roomNo 房间号
     */
    public void clear(String roomNo) {
        online.remove(roomNo);
        cursors.remove(roomNo);
    }

    /**
     * 单席位游标状态。
     *
     * @param userName  用户姓名
     * @param x         经度
     * @param y         纬度
     * @param updatedAt 更新时间
     */
    private record CursorState(String userName, double x, double y, OffsetDateTime updatedAt) {
    }
}
