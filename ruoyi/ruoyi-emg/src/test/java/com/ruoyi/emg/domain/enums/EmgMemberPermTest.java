package com.ruoyi.emg.domain.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 席位权限档测试。
 *
 * <p>依据：详设 V1.0 §14.2 的 emg_perm 字典（VIEW 仅查看、PLOT 可标绘、EDIT 可编辑）。
 * 权限是单调的，这里逐对断言，避免将来插入新档时把比较写成字符串判断。</p>
 *
 * @author 项目实施组
 */
class EmgMemberPermTest {

    @Test
    @DisplayName("EDIT ⊇ PLOT ⊇ VIEW")
    void ordering() {
        assertThat(EmgMemberPerm.EDIT.atLeast(EmgMemberPerm.PLOT)).isTrue();
        assertThat(EmgMemberPerm.EDIT.atLeast(EmgMemberPerm.EDIT)).isTrue();
        assertThat(EmgMemberPerm.PLOT.atLeast(EmgMemberPerm.VIEW)).isTrue();
        assertThat(EmgMemberPerm.PLOT.atLeast(EmgMemberPerm.EDIT)).isFalse();
        assertThat(EmgMemberPerm.VIEW.atLeast(EmgMemberPerm.PLOT)).isFalse();
        assertThat(EmgMemberPerm.VIEW.atLeast(null)).isTrue();
    }

    @Test
    @DisplayName("解析大小写容错，未知返回空")
    void parse() {
        assertThat(EmgMemberPerm.fromCode("plot")).contains(EmgMemberPerm.PLOT);
        assertThat(EmgMemberPerm.fromCode(" EDIT ")).contains(EmgMemberPerm.EDIT);
        assertThat(EmgMemberPerm.fromCode("ADMIN")).isEmpty();
        assertThat(EmgMemberPerm.fromCode(null)).isEmpty();
    }

    @Test
    @DisplayName("标签与方案字典一致")
    void labels() {
        assertThat(EmgMemberPerm.VIEW.getLabel()).isEqualTo("仅查看");
        assertThat(EmgMemberPerm.PLOT.getLabel()).isEqualTo("可标绘");
        assertThat(EmgMemberPerm.EDIT.getLabel()).isEqualTo("可编辑");
    }
}
