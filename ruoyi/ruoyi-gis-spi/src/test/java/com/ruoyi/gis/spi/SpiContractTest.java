package com.ruoyi.gis.spi;

import com.ruoyi.gis.spi.dto.FeatureBatchCmd;
import com.ruoyi.gis.spi.dto.FeatureDto;
import com.ruoyi.gis.spi.dto.FeaturePage;
import com.ruoyi.gis.spi.dto.FeatureQuery;
import com.ruoyi.gis.spi.dto.LayerRegisterCmd;
import com.ruoyi.gis.spi.dto.LayerVO;
import com.ruoyi.gis.spi.dto.PointTransform;
import com.ruoyi.gis.spi.dto.PointVO;
import com.ruoyi.gis.spi.dto.SpatialQuery;
import com.ruoyi.gis.spi.dto.WktTransform;
import com.ruoyi.gis.spi.enums.GeometryType;
import com.ruoyi.gis.spi.exception.SpiException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SPI 契约测试（Provider 侧）。
 *
 * <p>依据：V1.2 §6.15.4——SPI 变更必须通过契约测试，平台侧验证实现符合约定：
 * 空集合不返回 null、坐标必带 srid、错误码在表 6-11 内。</p>
 *
 * <p><b>这里测什么、不测什么</b>：本类只测契约层可独立验证的约定（DTO 不可变性、
 * 必填校验、方法签名稳定性）；实现类是否遵守（空集合、错误码）由
 * {@code SpiProviderContractTest} 在实现模块内验证——契约模块不能依赖实现模块，
 * 否则「业务只依赖契约」的边界当场就破了。</p>
 *
 * @author 项目实施组
 */
class SpiContractTest {

    @Test
    @DisplayName("12 个 SPI 接口全部存在且方法非空")
    void all_spi_interfaces_declared() {
        List<Class<?>> interfaces = List.of(
                ILayerSpi.class, IFeatureSpi.class, ISpatialQuerySpi.class, ICrsSpi.class,
                IAssetSpi.class, IBookmarkSpi.class, IAuditSpi.class, IPrintSpi.class,
                ITaskSpi.class, IPermissionSpi.class, IMapCommandSpi.class, IDictSpi.class);
        assertThat(interfaces).hasSize(12);
        for (Class<?> itf : interfaces) {
            assertThat(itf.isInterface()).as(itf.getSimpleName()).isTrue();
            assertThat(itf.getDeclaredMethods()).as(itf.getSimpleName() + " 方法").isNotEmpty();
        }
    }

    @Test
    @DisplayName("SPI 方法不声明受检异常，只允许 SpiException")
    void spi_methods_throw_no_checked_exception() {
        List<Class<?>> interfaces = List.of(
                ILayerSpi.class, IFeatureSpi.class, ISpatialQuerySpi.class, ICrsSpi.class,
                IAssetSpi.class, IBookmarkSpi.class, IAuditSpi.class, IPrintSpi.class,
                ITaskSpi.class, IPermissionSpi.class, IMapCommandSpi.class, IDictSpi.class);
        List<String> violations = new ArrayList<>();
        for (Class<?> itf : interfaces) {
            for (Method m : itf.getDeclaredMethods()) {
                for (Class<?> ex : m.getExceptionTypes()) {
                    if (!SpiException.class.isAssignableFrom(ex) && !ex.isAssignableFrom(IllegalArgumentException.class)) {
                        violations.add(itf.getSimpleName() + "#" + m.getName() + " throws " + ex.getSimpleName());
                    }
                }
            }
        }
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("契约 DTO 不可变：字段全 final、无 setter")
    void dtos_are_immutable() {
        List<Class<?>> dtos = List.of(
                LayerRegisterCmd.class, LayerVO.class, FeatureDto.class, FeatureBatchCmd.class,
                FeaturePage.class, FeatureQuery.class, SpatialQuery.class, WktTransform.class,
                PointTransform.class, PointVO.class);
        for (Class<?> dto : dtos) {
            for (var field : dto.getDeclaredFields()) {
                assertThat(Modifier.isFinal(field.getModifiers()))
                        .as(dto.getSimpleName() + "." + field.getName() + " 应为 final")
                        .isTrue();
            }
            for (Method m : dto.getDeclaredMethods()) {
                if (m.getName().startsWith("set") && m.getParameterCount() == 1) {
                    throw new AssertionError(dto.getSimpleName() + " 不允许有 setter：" + m.getName());
                }
            }
        }
    }

    @Test
    @DisplayName("坐标参数必带 srid：缺 srid 直接拒绝")
    void srid_is_mandatory() {
        assertThatThrownBy(() -> new LayerRegisterCmd("c1", "n", GeometryType.POINT, null,
                null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("srid");

        assertThatThrownBy(() -> new WktTransform("POINT(0 0)", null, 3857))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fromSrid");

        assertThatThrownBy(() -> new SpatialQuery(List.of(1L), "POINT(0 0)", null, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("srid");
    }

    @Test
    @DisplayName("集合入参为空时返回空集合而非 null")
    void collections_normalize_to_empty() {
        FeatureBatchCmd cmd = new FeatureBatchCmd(1L, 4490, null);
        assertThat(cmd.getFeatures()).isNotNull().isEmpty();

        SpatialQuery query = new SpatialQuery(List.of(1L), "POINT(0 0)", 4490, null, null, null, null);
        assertThat(query.getLayerIds()).isNotNull();

        FeatureQuery fq = new FeatureQuery(1L, null, null, null, null, null);
        assertThat(fq.getProps()).isNotNull().isEmpty();
    }

    @Test
    @DisplayName("必填字段为空时抛 IllegalArgumentException 并指明字段")
    void required_fields_rejected() {
        assertThatThrownBy(() -> new FeatureDto(null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("wkt");

        assertThatThrownBy(() -> new PointTransform(1.0, 2.0, null, 3857))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fromSrid");
    }
}