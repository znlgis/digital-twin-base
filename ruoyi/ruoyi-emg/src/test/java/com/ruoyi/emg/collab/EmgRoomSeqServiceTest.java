package com.ruoyi.emg.collab;

import com.ruoyi.emg.mapper.EmgRoomEventMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 房间序号分配器测试（本地降级路径）。
 *
 * <p>依据：详设 V1.0 §3.3/§3.4——序号必须在 Redis 丢数据后仍不回退。
 * 这里用「Redis 未装配」的 ObjectProvider 覆盖降级路径：首次取号以库内最大序号播种，
 * 之后本地递增；再验证不同房间互不影响、clear 后重新播种。</p>
 *
 * <p>Redis 路径本身依赖真实连接，单测不建网络；其正确性由「首次 INCR=1 时回填库内最大序号」
 * 这段实现保证，逻辑与本地路径同源（同一方法 {@code currentMaxSeq}）。</p>
 *
 * @author 项目实施组
 */
class EmgRoomSeqServiceTest {

    @SuppressWarnings("unchecked")
    private final ObjectProvider<StringRedisTemplate> noRedis = mock(ObjectProvider.class);

    @Test
    @DisplayName("首次取号以库内最大序号播种")
    void seed_from_database() {
        EmgRoomEventMapper mapper = mock(EmgRoomEventMapper.class);
        when(mapper.selectMaxSeq(1L)).thenReturn(41L);
        EmgRoomSeqService service = new EmgRoomSeqService(noRedis, mapper);
        assertThat(service.nextSeq("FIRE202601130001", 1L)).isEqualTo(42L);
        assertThat(service.nextSeq("FIRE202601130001", 1L)).isEqualTo(43L);
    }

    @Test
    @DisplayName("无事件时从 1 开始且严格递增")
    void start_from_one() {
        EmgRoomEventMapper mapper = mock(EmgRoomEventMapper.class);
        when(mapper.selectMaxSeq(2L)).thenReturn(0L);
        EmgRoomSeqService service = new EmgRoomSeqService(noRedis, mapper);
        assertThat(service.nextSeq("FIRE202601130002", 2L)).isEqualTo(1L);
        assertThat(service.nextSeq("FIRE202601130002", 2L)).isEqualTo(2L);
    }

    @Test
    @DisplayName("不同房间的序号互不影响")
    void isolated_by_room() {
        EmgRoomEventMapper mapper = mock(EmgRoomEventMapper.class);
        when(mapper.selectMaxSeq(1L)).thenReturn(9L);
        when(mapper.selectMaxSeq(2L)).thenReturn(99L);
        EmgRoomSeqService service = new EmgRoomSeqService(noRedis, mapper);
        assertThat(service.nextSeq("ROOM-A", 1L)).isEqualTo(10L);
        assertThat(service.nextSeq("ROOM-B", 2L)).isEqualTo(100L);
        assertThat(service.nextSeq("ROOM-A", 1L)).isEqualTo(11L);
    }

    @Test
    @DisplayName("clear 后本地计数被清理，下次重新以库内最大序号播种")
    void clear_resets_local_counter() {
        EmgRoomEventMapper mapper = mock(EmgRoomEventMapper.class);
        when(mapper.selectMaxSeq(1L)).thenReturn(5L);
        EmgRoomSeqService service = new EmgRoomSeqService(noRedis, mapper);
        assertThat(service.nextSeq("FIRE202601130001", 1L)).isEqualTo(6L);
        service.clear("FIRE202601130001");
        assertThat(service.nextSeq("FIRE202601130001", 1L)).isEqualTo(6L);
    }

    @Test
    @DisplayName("currentMaxSeq 以数据库为准")
    void current_max_from_database() {
        EmgRoomEventMapper mapper = mock(EmgRoomEventMapper.class);
        when(mapper.selectMaxSeq(1L)).thenReturn(123L);
        EmgRoomSeqService service = new EmgRoomSeqService(noRedis, mapper);
        assertThat(service.currentMaxSeq(1L)).isEqualTo(123L);
        assertThat(service.currentMaxSeq(null)).isZero();
    }
}
