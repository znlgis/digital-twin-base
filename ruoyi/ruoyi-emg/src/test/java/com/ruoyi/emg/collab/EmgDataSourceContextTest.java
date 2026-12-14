package com.ruoyi.emg.collab;

import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.framework.datasource.DynamicDataSourceContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 数据源切换辅助测试。
 *
 * <p>为什么要专门测：这是一个「嵌套切面会清空上下文」的平台行为补偿，
 * 一旦恢复逻辑写错，业务查询会悄悄落到 MySQL 的 master 库并报表不存在——
 * 在单测里不会暴露，只有集成时才偶发。因此这里断言三种调用形态的进出上下文。</p>
 *
 * @author 项目实施组
 */
class EmgDataSourceContextTest {

    @AfterEach
    void tearDown() {
        DynamicDataSourceContextHolder.clearDataSourceType();
    }

    @Test
    @DisplayName("空上下文进入 slave，退出后恢复为空")
    void empty_context_restored() {
        String result = EmgDataSourceContext.runOnSlave(() -> {
            assertThat(DynamicDataSourceContextHolder.getDataSourceType()).isEqualTo("SLAVE");
            return "ok";
        });
        assertThat(result).isEqualTo("ok");
        assertThat(DynamicDataSourceContextHolder.getDataSourceType()).isNull();
    }

    @Test
    @DisplayName("外层为 master 时，内层 slave 退出后恢复为 master")
    void nested_restores_outer() {
        DynamicDataSourceContextHolder.setDataSourceType(DataSourceType.MASTER.name());
        EmgDataSourceContext.runOnSlave(() -> {
            assertThat(DynamicDataSourceContextHolder.getDataSourceType()).isEqualTo("SLAVE");
            return null;
        });
        assertThat(DynamicDataSourceContextHolder.getDataSourceType()).isEqualTo("MASTER");
    }

    @Test
    @DisplayName("异常时同样恢复外层上下文")
    void restores_on_exception() {
        DynamicDataSourceContextHolder.setDataSourceType(DataSourceType.MASTER.name());
        assertThatThrownBy(() -> EmgDataSourceContext.runOnSlave(() -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(DynamicDataSourceContextHolder.getDataSourceType()).isEqualTo("MASTER");
    }

    @Test
    @DisplayName("runOnMaster 用于读平台系统表")
    void run_on_master() {
        EmgDataSourceContext.runOnMaster(() -> {
            assertThat(DynamicDataSourceContextHolder.getDataSourceType()).isEqualTo("MASTER");
            return null;
        });
        assertThat(DynamicDataSourceContextHolder.getDataSourceType()).isNull();
    }
}
