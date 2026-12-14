package com.ruoyi.gis.spi;

import com.ruoyi.gis.spi.dto.*;
import com.ruoyi.gis.spi.exception.SpiException;

/**
 * 要素契约：批量写、单条更新、逻辑删除、分页查询、计数。
 *
 * <p>批量写单次上限 1000 条，pageSize 上限 500（V1.2 §6.15.2）；</p>
 * <p>坐标一律显式携带 srid，方法内部不得假定 4490。</p>
 *
 * <p>接口编号 SPI-02；约定超时 10 秒（V1.2 §6.15.2 表 6-10）。</p>
 *
 * <p><b>实现约定</b>：实现类在平台实现模块（ruoyi-gis）内以 @Service 暴露，
 * 业务模块通过构造器注入使用；同进程时为本地实现，独立部署时替换为 HTTP 适配器，
 * 业务代码不感知差异（V1.2 §3.11.1）。</p>
 *
 * <p><b>异常约定</b>：只抛 {@link SpiException}（业务错误码）与
 * {@link IllegalArgumentException}（参数非法），不抛受检异常、不吞异常。</p>
 *
 * @author 项目实施组
 */
public interface IFeatureSpi {


    /**
     * 批量写入要素。
     *
     * @param cmd 图层、坐标系统与要素清单
     * @return 逐条结果（部分成功语义）
     * @throws SpiException 几何非法（2010）或图层不存在（2007）
     */
    FeatureSaveResult batchSave(FeatureBatchCmd cmd);

    /**
     * 更新单条要素的几何或属性。
     *
     * @param cmd 图层、要素 UUID 与变更内容
     * @return 是否更新成功
     * @throws SpiException 要素不存在或几何非法（2010）
     */
    Boolean update(FeatureUpdateCmd cmd);

    /**
     * 逻辑删除要素。
     *
     * @param layerId 图层 ID
     * @param featureUuids 要素 UUID 清单，上限 1000
     * @return 受影响条数
     * @throws SpiException 图层不存在（2007）
     */
    Integer delete(Long layerId, java.util.List<String> featureUuids);

    /**
     * 按空间与属性条件分页查询。
     *
     * @param query 查询条件
     * @return 分页结果，无数据时 rows 为空集合
     * @throws SpiException 空间条件非法（2010）
     */
    FeaturePage page(FeatureQuery query);

    /**
     * 统计图层要素总数。
     *
     * @param layerId 图层 ID
     * @return 要素数，0 表示空图层
     * @throws SpiException 图层不存在（2007）
     */
    Long count(Long layerId);
}
