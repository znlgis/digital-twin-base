package com.ruoyi.emg.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 房间口令哈希测试。
 *
 * <p>依据：详设 V1.0 §5.3（只存哈希与盐）与 §9.2。断言重点：不存明文、
 * 盐每次不同、迭代次数编码在盐里（用于静默升级）、错误口令不通过。</p>
 *
 * @author 项目实施组
 */
class EmgRoomPasswordEncoderTest {

    /** 测试用低迭代次数，避免每次哈希拖慢用例；下限校验单独覆盖 */
    private final EmgRoomPasswordEncoder encoder = new EmgRoomPasswordEncoder(1000);

    @Test
    @DisplayName("哈希不等于明文，且盐包含迭代次数")
    void encode_never_returns_plaintext() {
        EmgRoomPasswordEncoder.PasswordHash hash = encoder.encode("Room123456");
        assertThat(hash.hash()).isNotEqualTo("Room123456");
        assertThat(hash.salt()).startsWith("1000$");
        assertThat(hash.hash()).isNotBlank();
        assertThat(hash.salt().length()).isLessThanOrEqualTo(32);
    }

    @Test
    @DisplayName("同一口令两次编码得到不同盐与不同哈希")
    void salt_is_random() {
        EmgRoomPasswordEncoder.PasswordHash first = encoder.encode("Room123456");
        EmgRoomPasswordEncoder.PasswordHash second = encoder.encode("Room123456");
        assertThat(first.salt()).isNotEqualTo(second.salt());
        assertThat(first.hash()).isNotEqualTo(second.hash());
    }

    @Test
    @DisplayName("正确口令通过、错误口令不通过")
    void matches() {
        EmgRoomPasswordEncoder.PasswordHash hash = encoder.encode("Room123456");
        assertThat(encoder.matches("Room123456", hash.hash(), hash.salt())).isTrue();
        assertThat(encoder.matches("Room123457", hash.hash(), hash.salt())).isFalse();
        assertThat(encoder.matches(null, hash.hash(), hash.salt())).isFalse();
        assertThat(encoder.matches("Room123456", null, hash.salt())).isFalse();
        assertThat(encoder.matches("Room123456", hash.hash(), null)).isFalse();
    }

    @Test
    @DisplayName("盐格式非法时不抛异常，按不匹配处理")
    void malformed_salt_is_rejected() {
        EmgRoomPasswordEncoder.PasswordHash hash = encoder.encode("Room123456");
        assertThat(encoder.matches("Room123456", hash.hash(), "not-a-valid-salt")).isFalse();
        assertThat(encoder.matches("Room123456", hash.hash(), "abc$xyz")).isFalse();
    }

    @Test
    @DisplayName("迭代次数低于旧配置时需要升级")
    void needs_upgrade() {
        EmgRoomPasswordEncoder.PasswordHash hash = new EmgRoomPasswordEncoder(1000).encode("Room123456");
        assertThat(new EmgRoomPasswordEncoder(2000).needsUpgrade(hash.salt())).isTrue();
        assertThat(new EmgRoomPasswordEncoder(1000).needsUpgrade(hash.salt())).isFalse();
        assertThat(encoder.needsUpgrade(null)).isTrue();
    }

    @Test
    @DisplayName("迭代次数小于 1000 配置非法，拒绝启动")
    void reject_too_few_iterations() {
        assertThatThrownBy(() -> new EmgRoomPasswordEncoder(999))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("password-iterations");
    }
}
