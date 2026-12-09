package com.ruoyi.gis.spatial;

import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.spatial.model.FormatType;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 读写实现工厂。
 *
 * <p>按格式返回对应的 Reader/Writer 实现。注册关系集中在构造器中，
 * <b>新增格式只需在工厂登记一行，不改调用方</b>。</p>
 *
 * <p>当前为骨架：实现类随 P1 阶段（WBS-P101 SHP 与 GeoJSON 读写）落地，
 * 未注册的格式抛出 1002，避免静默走错路线。</p>
 *
 * @author 项目实施组
 */
@org.springframework.stereotype.Component
public class SpatialIoFactory {

    /** 读实现提供者：按格式惰性构造，避免启动期加载全部引擎 */
    private final Map<FormatType, Supplier<?>> readers = new EnumMap<>(FormatType.class);

    /** 写实现提供者 */
    private final Map<FormatType, Function<String, ?>> writers = new EnumMap<>(FormatType.class);

    public SpatialIoFactory() {
        // 注册位（P1 阶段填充）：
        // readers.put(FormatType.SHP, ShpReader::new);
        // readers.put(FormatType.GEOJSON, GeoJsonReader::new);
        // readers.put(FormatType.POSTGIS, PostgisReader::new);
        // readers.put(FormatType.FILEGDB, FileGdbReader::new);  // 需 GDAL 引擎
        // writers.put(FormatType.SHP, key -> new ShpWriter());
        // writers.put(FormatType.GEOJSON, key -> new GeoJsonWriter());
        // writers.put(FormatType.POSTGIS, key -> new PostgisWriter());
    }

    /**
     * 取得读实现。
     *
     * @param format 数据格式
     * @param <T>    读实现类型
     * @return 读实现
     * @throws SpatialException 格式未注册
     */
    @SuppressWarnings("unchecked")
    public <T> T readerFor(FormatType format) throws SpatialException {
        Supplier<?> supplier = readers.get(format);
        if (supplier == null) {
            throw new SpatialException(GisErrorCode.UNSUPPORTED_FORMAT,
                    "读取实现尚未注册：" + format);
        }
        return (T) supplier.get();
    }

    /**
     * 取得写实现。
     *
     * @param targetType 目标类型，取值见 WriteRequest 的 TYPE_* 常量
     * @param <T>        写实现类型
     * @return 写实现
     * @throws SpatialException 目标类型未注册
     */
    @SuppressWarnings("unchecked")
    public <T> T writerFor(String targetType) throws SpatialException {
        Function<String, ?> fn = writers.get(toFormat(targetType));
        if (fn == null) {
            throw new SpatialException(GisErrorCode.UNSUPPORTED_FORMAT,
                    "写出实现尚未注册：" + targetType);
        }
        return (T) fn.apply(targetType);
    }

    /**
     * 写出目标类型转格式枚举。
     *
     * @param targetType SHP / GEOJSON / POSTGIS
     * @return 格式枚举
     * @throws SpatialException 取值非法
     */
    private FormatType toFormat(String targetType) throws SpatialException {
        if (targetType == null) {
            throw new SpatialException(GisErrorCode.PARAM_MISSING, "targetType 不能为空");
        }
        switch (targetType.toUpperCase(java.util.Locale.ROOT)) {
            case "SHP":
                return FormatType.SHP;
            case "GEOJSON":
                return FormatType.GEOJSON;
            case "POSTGIS":
                return FormatType.POSTGIS;
            default:
                throw new SpatialException(GisErrorCode.UNSUPPORTED_FORMAT,
                        "不支持的写出目标：" + targetType);
        }
    }
}
