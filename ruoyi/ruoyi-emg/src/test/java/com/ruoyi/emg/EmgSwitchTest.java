package com.ruoyi.emg;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 业务开关降级验证（V1.2 §12.11 用例 P12-33 的静态可验证部分）。
 *
 * <p>P12-33 的完整形态要在打包流水线里以 {@code --emg.enabled=false} 真实启动并跑 6 条平台主链路，
 * 那需要数据库与地图容器，单测跑不了。这里验证“开关存在且默认关闭”这部分——
 * 它是 P12-33 能否成立的前提：如果注解写错或默认值写成 true，真实冒烟必然失败。</p>
 *
 * <p>三条断言对应三种真实失效方式：</p>
 * <ul>
 *   <li>注解 missing：任何部署都会加载业务类，纯平台交付不再是纯平台；</li>
 *   <li>havingValue 写错（如 "1"）：配置为 true 时反而不装配，业务上线却没有任何 Bean；</li>
 *   <li>默认值为 true：忘了带参数启动就 silently 开启业务，验收环境与生产环境不一致。</li>
 * </ul>
 *
 * @author 项目实施组
 */
class EmgSwitchTest {

    @Test
    @DisplayName("P12-33 业务装配由 emg.enabled 条件控制")
    void auto_configuration_is_conditional() {
        ConditionalOnProperty cond = EmgAutoConfiguration.class.getAnnotation(ConditionalOnProperty.class);
        assertThat(cond).as("EmgAutoConfiguration 必须带 @ConditionalOnProperty").isNotNull();
        assertThat(cond.name()).contains("emg.enabled");
        assertThat(cond.havingValue()).isEqualTo("true");
    }

    @Test
    @DisplayName("P12-33 开关打开时扫描 com.ruoyi.emg 全包")
    void auto_configuration_scans_business_packages() {
        assertThat(EmgAutoConfiguration.class.isAnnotationPresent(Configuration.class)).isTrue();
        ComponentScan scan = EmgAutoConfiguration.class.getAnnotation(ComponentScan.class);
        assertThat(scan).as("必须显式声明扫描包，否则业务 Bean 不会装配").isNotNull();
        assertThat(scan.basePackages()).containsExactly("com.ruoyi.emg");
    }

    @Test
    @DisplayName("P12-33 emg.enabled 在配置中默认关闭")
    void enabled_defaults_to_false() throws Exception {
        // 从启动模块的配置源读：本测试在 emg 模块，配置在 admin 模块，按相对路径回溯
        Path yml = Path.of("..", "ruoyi-admin", "src", "main", "resources", "application.yml");
        assertThat(yml).as("application.yml 路径").exists();
        String text = Files.readString(yml);
        assertThat(text)
                .as("必须声明 emg.enabled 且默认值为 false（EMG_ENABLED:false）")
                .containsPattern("emg:\\s*\\n\\s+enabled:\\s*\\$\\{EMG_ENABLED:false}");
    }
}