package com.ruoyi.gis.spatial;

import com.ruoyi.gis.spatial.model.ReadRequest;
import com.ruoyi.gis.spatial.model.SpatialLayer;
import com.ruoyi.gis.spatial.model.ValidationResult;
import com.ruoyi.gis.spatial.model.WriteRequest;

/**
 * 空间数据管道适配接口（强制边界）。
 *
 * <p><b>业务代码不允许直接调用 OGU4J API，只能依赖本接口。</b>
 * 目的：把"第三方库不可维护"的风险限制在一个包内，未来可替换为
 * GeoTools 原生实现或 GDAL 命令行封装而不影响上层业务。</p>
 *
 * <p>接口只有四个方法：读、写、转换、校验，覆盖全部空间数据管道操作；
 * 新增格式只新增 Reader/Writer 实现，不改本接口。</p>
 *
 * @author 项目实施组
 */
public interface SpatialIoService {

    /**
     * 读取矢量图层：SHP / GeoJSON / GeoPackage / FileGDB / PostGIS 统一抽象。
     *
     * @param request 读取请求
     * @return 统一图层模型
     * @throws SpatialException 解析失败、坐标系识别失败等
     */
    SpatialLayer read(ReadRequest request) throws SpatialException;

    /**
     * 写出矢量图层：SHP（zip）/ GeoJSON / PostGIS。
     *
     * @param layer   图层数据
     * @param request 写出请求
     * @throws SpatialException 写出失败
     */
    void write(SpatialLayer layer, WriteRequest request) throws SpatialException;

    /**
     * 坐标转换：4490 &lt;-&gt; 4326 &lt;-&gt; 3857，以及高斯投影带。
     *
     * @param layer      源图层
     * @param targetWkid 目标坐标系 EPSG 代码
     * @return 转换后的新图层（不修改入参）
     * @throws SpatialException 转换失败
     */
    SpatialLayer transform(SpatialLayer layer, int targetWkid) throws SpatialException;

    /**
     * 几何质量校验：自相交、环闭合、坐标越界、类型一致性。
     *
     * @param layer 待校验图层
     * @return 校验结果
     */
    ValidationResult validate(SpatialLayer layer);
}
