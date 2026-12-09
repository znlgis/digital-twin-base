package com.ruoyi.gis;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * 分层约束测试。
 *
 * <p>把设计说明书 2.4 节的分层规则用 ArchUnit 固化为可执行断言，
 * 违反规则的代码在 CI 阶段直接失败，而不是靠口头约定。</p>
 *
 * <p><b>关于 allowEmptyShould：</b>骨架阶段部分目标包（如 task.handler、mapper）
 * 还没有类，ArchUnit 默认会把"规则未检查到任何类"判为失败。这里显式允许空匹配，
 * 规则在包出现类之后自动生效，无需改测试。</p>
 *
 * @author 项目实施组
 */
class ArchitectureTest {

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.ruoyi.gis");
    }

    @Test
    @DisplayName("controller 层不得直接依赖 mapper")
    void controllers_must_not_use_mapper() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("..controller..")
                .should().dependOnClassesThat().resideInAPackage("..mapper..")
                .allowEmptyShould(true);
        assertDoesNotThrow(() -> rule.check(classes), "controller 层不得直接依赖 mapper");
    }

    @Test
    @DisplayName("OGU4J 只允许出现在 spatial 包内")
    void ogu4j_only_in_spatial() {
        ArchRule rule = noClasses()
                .that().resideOutsideOfPackage("..spatial..")
                .should().dependOnClassesThat().resideInAPackage("com.znlgis.ogu4j..")
                .allowEmptyShould(true);
        assertDoesNotThrow(() -> rule.check(classes), "OGU4J 只允许出现在 spatial 包内");
    }

    @Test
    @DisplayName("spatial 层不得依赖 service 层")
    void spatial_must_not_depend_on_service() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("..spatial..")
                .should().dependOnClassesThat().resideInAPackage("..service..")
                .allowEmptyShould(true);
        assertDoesNotThrow(() -> rule.check(classes), "spatial 层不得依赖 service 层");
    }

    @Test
    @DisplayName("task.handler 不得依赖 Web 上下文")
    void task_handlers_have_no_web_deps() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("..task.handler..")
                .should().dependOnClassesThat()
                .resideInAnyPackage("..controller..", "jakarta.servlet..")
                .allowEmptyShould(true);
        assertDoesNotThrow(() -> rule.check(classes), "task.handler 不得依赖 Web 上下文");
    }
}
