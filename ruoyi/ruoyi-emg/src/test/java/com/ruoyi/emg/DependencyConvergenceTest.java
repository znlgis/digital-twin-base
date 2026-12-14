package com.ruoyi.emg;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 业务模块依赖收敛测试（在 ruoyi-emg 模块内执行）。
 *
 * <p>依据：V1.2 §2.12.1 / §12.11——业务只允许依赖 {@code ruoyi-gis-spi} 与框架层，
 * 不得依赖平台实现 {@code ruoyi-gis}。</p>
 *
 * <p><b>为什么用类加载而不是读 pom.xml</b>：读 pom 只能证明“声明里没有”，
 * 证明不了“运行时拿不到”；传递依赖、provided 作用域、测试依赖都可能把实现类带进来。
 * 这里直接问类加载器：契约接口必须能加载，平台实现必须加载不到。</p>
 *
 * @author 项目实施组
 */
class DependencyConvergenceTest {

    @Test
    @DisplayName("契约接口在业务模块类路径上可见")
    void spi_contract_is_on_classpath() {
        assertThatCode(() -> Class.forName("com.ruoyi.gis.spi.ILayerSpi"))
                .as("业务必须能编译并加载契约接口")
                .doesNotThrowAnyException();
        assertThatCode(() -> Class.forName("com.ruoyi.gis.spi.exception.SpiException"))
                .as("契约异常也必须在类路径上，业务才能捕获")
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("平台实现类不在业务模块类路径上")
    void platform_impl_is_not_on_classpath() {
        // 任取一个平台实现类：能加载到就说明依赖收敛被破坏
        assertThatThrownBy(() -> Class.forName("com.ruoyi.gis.spi.impl.LayerSpiImpl"))
                .as("业务模块不得依赖 ruoyi-gis 实现，LayerSpiImpl 不应出现在类路径")
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    @DisplayName("业务模块只声明契约与框架两个项目内依赖")
    void pom_declares_only_contract_and_framework() {
        // 与上面的类加载断言互为补充：类加载证明运行时，这里证明声明意图
        assertThat(grepPom("ruoyi-gis</artifactId>")).as("不得声明 ruoyi-gis 依赖").isFalse();
        assertThat(grepPom("ruoyi-gis-spi</artifactId>")).as("必须声明 ruoyi-gis-spi 依赖").isTrue();
    }

    /**
     * 在 pom 中查找构件声明。
     *
     * @param artifactName 构件名片段（含结束标签，避免误匹配 ruoyi-gis-spi）
     * @return 是否存在
     */
    private boolean grepPom(String artifactName) {
        try {
            java.nio.file.Path pom = java.nio.file.Path.of("pom.xml");
            if (!java.nio.file.Files.exists(pom)) {
                return false;
            }
            return java.nio.file.Files.readString(pom).contains(artifactName);
        } catch (java.io.IOException e) {
            return false;
        }
    }
}
