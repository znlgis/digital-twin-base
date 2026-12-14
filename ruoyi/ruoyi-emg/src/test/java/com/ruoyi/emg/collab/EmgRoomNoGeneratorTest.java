package com.ruoyi.emg.collab;

import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.mapper.EmgRoomMapper;
import com.ruoyi.emg.support.MutableClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 房间号生成器测试。
 *
 * <p>依据：B0 任务书的房间号规则（事件类型编码 + 8 位日期 + 4 位序列）与详设 §5.3。
 * 用固定时钟把日期段钉死，断言前缀、补零与序列递增；并覆盖单日耗尽与非法类型两个错误分支。</p>
 *
 * @author 项目实施组
 */
class EmgRoomNoGeneratorTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-13T02:30:00Z"),
            ZoneId.of("Asia/Shanghai"));

    @Test
    @DisplayName("首号形如 FIRE202601130001")
    void first_room_no() {
        EmgRoomMapper mapper = mock(EmgRoomMapper.class);
        when(mapper.selectMaxRoomNoByPrefix(anyString())).thenReturn(null);
        EmgRoomNoGenerator generator = new EmgRoomNoGenerator(mapper, clock);
        assertThat(generator.generate("FIRE")).isEqualTo("FIRE202601130001");
    }

    @Test
    @DisplayName("序列取当日最大值 +1，并按 4 位补零")
    void next_sequence() {
        EmgRoomMapper mapper = mock(EmgRoomMapper.class);
        when(mapper.selectMaxRoomNoByPrefix("FLOOD20260113")).thenReturn("FLOOD202601130041");
        EmgRoomNoGenerator generator = new EmgRoomNoGenerator(mapper, clock);
        assertThat(generator.generate("内涝")).isEqualTo("FLOOD202601130042");
    }

    @Test
    @DisplayName("中文标签归一化为编码")
    void chinese_label_normalized() {
        EmgRoomMapper mapper = mock(EmgRoomMapper.class);
        when(mapper.selectMaxRoomNoByPrefix(anyString())).thenReturn(null);
        EmgRoomNoGenerator generator = new EmgRoomNoGenerator(mapper, clock);
        assertThat(generator.generate("危化品")).startsWith("HAZMAT20260113");
    }

    @Test
    @DisplayName("单日序列超过 9999 抛 6108")
    void sequence_exhausted() {
        EmgRoomMapper mapper = mock(EmgRoomMapper.class);
        when(mapper.selectMaxRoomNoByPrefix("FIRE20260113")).thenReturn("FIRE202601139999");
        EmgRoomNoGenerator generator = new EmgRoomNoGenerator(mapper, clock);
        assertThatThrownBy(() -> generator.generate("FIRE"))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_FIELD_OUT_OF_RANGE);
    }

    @Test
    @DisplayName("非法事件类型抛 6101")
    void invalid_event_type() {
        EmgRoomMapper mapper = mock(EmgRoomMapper.class);
        EmgRoomNoGenerator generator = new EmgRoomNoGenerator(mapper, clock);
        assertThatThrownBy(() -> generator.generate("1BAD"))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_PARAM_INVALID);
    }

    @Test
    @DisplayName("可解析房间号中的日期段")
    void parse_date() {
        assertThat(EmgRoomNoGenerator.parseDate("FIRE202601130001"))
                .contains(LocalDate.of(2026, 1, 13));
        assertThat(EmgRoomNoGenerator.parseDate("bad")).isEmpty();
        assertThat(EmgRoomNoGenerator.parseDate(null)).isEmpty();
    }
}
