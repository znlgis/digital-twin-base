package com.ruoyi.web;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * 平台—业务分层边界测试（在启动模块执行）。
 *
 * <p>依据：V1.3 §4.9.4 表 4-14 与 V1.2 §12.11 用例 P12-31 / P12-32。</p>
 *
 * <p><b>为什么放在 ruoyi-admin 而不是 ruoyi-emg</b>：ArchUnit 只能看到类路径上的类。
 * 业务模块按依赖收敛规则<b>不依赖</b> ruoyi-gis，因此在 emg 模块里导入 {@code com.ruoyi.gis}
 * 会静默得到空集合，“平台不得依赖业务”这条规则永远零违规——测试绿，但什么都没验证。
 * 这是本类第一版踩过的真实坑：加上“匹配集非空”断言后立刻变红，才暴露出位置放错了。
 * 启动模块 同时依赖平台实现与业务实现，是唯一能同时看见两侧的位置。</p>
 *
 * @author 项目实施组
 */
class BoundaryTest {

    private static JavaClasses allClasses;

    @BeforeAll
    static void importClasses() {
        allClasses = new ClassFileImporter()
                .importPackages("com.ruoyi.gis", "com.ruoyi.emg");
    }

    @AfterAll
    static void rulesMustCoverBothSides() {
        long platform = allClasses.stream()
                .filter(c -> c.getPackageName().startsWith("com.ruoyi.gis")).count();
        long business = allClasses.stream()
                .filter(c -> c.getPackageName().startsWith("com.ruoyi.emg")).count();
        assertThat(platform).as("P12-31/P12-32 的匹配集（平台侧）").isGreaterThan(50);
        assertThat(business).as("P12-32 的匹配集（业务侧）").isGreaterThan(0);
    }

    @Test
    @DisplayName("P12-31 平台不得依赖业务")
    void platform_must_not_use_business() {
        var rule = noClasses()
                .that().resideInAPackage("com.ruoyi.gis..")
                .should().dependOnClassesThat().resideInAPackage("com.ruoyi.emg..")
                .because("业务可依赖平台契约，平台不得反向依赖业务（V1.3 §4.9.1）");
        assertDoesNotThrow(() -> rule.check(allClasses));
    }

    @Test
    @DisplayName("P12-32 业务只依赖契约层，不得碰平台实现")
    void business_only_depends_on_spi() {
        var rule = noClasses()
                .that().resideInAPackage("com.ruoyi.emg..")
                .should().dependOnClassesThat()
                .resideInAnyPackage(
                        "com.ruoyi.gis.controller..",
                        "com.ruoyi.gis.service..",
                        "com.ruoyi.gis.mapper..",
                        "com.ruoyi.gis.spatial..",
                        "com.ruoyi.gis.task..",
                        "com.ruoyi.gis.three..",
                        "com.ruoyi.gis.upload..",
                        "com.ruoyi.gis.spi.impl..",
                        "com.ruoyi.gis.common..")
                .because("业务只能依赖 com.ruoyi.gis.spi（V1.3 §2.7.3 / V1.2 §12.11）");
        assertDoesNotThrow(() -> rule.check(allClasses));
    }

    @Test
    @DisplayName("契约层不得引入平台实现、JDBC 与 GIS 库")
    void spi_must_not_depend_on_impl() {
        // 只针对契约模块的四个包；com.ruoyi.gis.spi.impl 是平台侧实现，允许依赖平台
        var rule = noClasses()
                .that().resideInAnyPackage(
                        "com.ruoyi.gis.spi",
                        "com.ruoyi.gis.spi.dto..",
                        "com.ruoyi.gis.spi.enums..",
                        "com.ruoyi.gis.spi.exception..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.ruoyi.gis.controller..",
                        "com.ruoyi.gis.service..",
                        "com.ruoyi.gis.mapper..",
                        "com.ruoyi.gis.spatial..",
                        "com.ruoyi.gis.task..",
                        "com.ruoyi.gis.upload..",
                        "java.sql..",
                        "javax.sql..",
                        "org.springframework.transaction..",
                        "org.springframework.jdbc..",
                        "com.znlgis.ogu4j..",
                        "org.locationtech.jts..")
                .because("契约层零实现依赖（V1.3 §2.7.3 / V1.2 §2.12.1）");
        assertDoesNotThrow(() -> rule.check(allClasses));
    }
}
