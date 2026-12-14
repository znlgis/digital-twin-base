package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.log.EmgCompensationRecorder;
import com.ruoyi.gis.spi.ICrsSpi;
import com.ruoyi.gis.spi.dto.PointTransform;
import com.ruoyi.gis.spi.dto.PointVO;
import com.ruoyi.gis.spi.dto.WktTransform;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * SPI-04 坐标转换适配器。
 *
 * <p>依据：表 3-2——超时 1 秒、重试 2 次、失败「抛 6032，阻断当前操作」。
 * 坐标转换结果会被直接写进几何或用于定位，错的坐标比没有坐标更危险，因此这里选择
 * 「失败即阻断」，不提供任何兜底值。</p>
 *
 * <p>重试次数取 2 次（表 3-2 中最多）：转换是无状态纯函数，重试没有副作用，
 * 而超时通常来自首次加载坐标系库的抖动，重试往往就能成功。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgCrsSpiAdapter extends AbstractEmgSpiAdapter {

    private final ObjectProvider<ICrsSpi> crsSpiProvider;

    /**
     * 构造适配器。
     *
     * @param invoker              SPI 执行器
     * @param compensationRecorder 待补偿登记器
     * @param crsSpiProvider       平台坐标转换契约实现，可缺失
     */
    public EmgCrsSpiAdapter(EmgSpiInvoker invoker, EmgCompensationRecorder compensationRecorder,
                            ObjectProvider<ICrsSpi> crsSpiProvider) {
        super(invoker, compensationRecorder);
        this.crsSpiProvider = crsSpiProvider;
    }

    /**
     * 转换 WKT。
     *
     * @param transform 转换参数
     * @return 转换后的 WKT
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 平台不可用抛 6032
     */
    public String transformWkt(WktTransform transform) {
        ICrsSpi spi = requireSpi("WKT 坐标转换");
        return callOrThrow(EmgSpiCallPolicy.CRS, true, "WKT 坐标转换", () -> spi.transformWkt(transform));
    }

    /**
     * 转换单点。
     *
     * @param transform 转换参数
     * @return 转换后的点
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 平台不可用抛 6032
     */
    public PointVO transformPoint(PointTransform transform) {
        ICrsSpi spi = requireSpi("点坐标转换");
        return callOrThrow(EmgSpiCallPolicy.CRS, true, "点坐标转换", () -> spi.transformPoint(transform));
    }

    /**
     * 取必需实现。
     *
     * @param scenario 场景描述
     * @return 平台实现
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 未装配抛 6032
     */
    private ICrsSpi requireSpi(String scenario) {
        ICrsSpi spi = spiOrNull(crsSpiProvider);
        if (spi == null) {
            compensationRecorder.record(EmgSpiCallPolicy.CRS.getSpiId(), scenario, "平台坐标契约未装配");
            throw new com.ruoyi.emg.domain.exception.EmgBizException(
                    com.ruoyi.emg.domain.exception.EmgErrorCode.PLATFORM_UNAVAILABLE,
                    "平台坐标契约未装配，无法完成" + scenario);
        }
        return spi;
    }
}
