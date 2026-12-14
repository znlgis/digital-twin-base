package com.ruoyi.gis.spi.impl;

import com.ruoyi.gis.spatial.impl.CrsTransformFacade;
import com.ruoyi.gis.spi.ICrsSpi;
import com.ruoyi.gis.spi.dto.PointTransform;
import com.ruoyi.gis.spi.dto.PointVO;
import com.ruoyi.gis.spi.dto.WktTransform;
import org.springframework.stereotype.Service;

/**
 * SPI-04 坐标转换契约实现。
 *
 * <p>转换逻辑全部在 {@link CrsTransformFacade}，本类只做参数校验与 DTO 组装；
 * 业务侧不允许自行换算坐标（V1.2 §6.15.1）。</p>
 *
 * @author 项目实施组
 */
@Service
public class CrsSpiImpl implements ICrsSpi {

    private final CrsTransformFacade crsFacade;

    public CrsSpiImpl(CrsTransformFacade crsFacade) {
        this.crsFacade = crsFacade;
    }

    @Override
    public String transformWkt(WktTransform transform) {
        return SpiExceptionMapper.call(() ->
                crsFacade.transformWkt(transform.getWkt(), transform.getFromSrid(), transform.getToSrid()));
    }

    @Override
    public PointVO transformPoint(PointTransform transform) {
        double[] xy = SpiExceptionMapper.call(() -> crsFacade.transformPoint(
                transform.getX(), transform.getY(), transform.getFromSrid(), transform.getToSrid()));
        return new PointVO(xy[0], xy[1], transform.getToSrid());
    }
}
