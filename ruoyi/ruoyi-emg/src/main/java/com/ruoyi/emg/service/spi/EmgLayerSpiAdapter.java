package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.log.EmgCompensationRecorder;
import com.ruoyi.gis.spi.ILayerSpi;
import com.ruoyi.gis.spi.dto.LayerRegisterCmd;
import com.ruoyi.gis.spi.dto.LayerStyleCmd;
import com.ruoyi.gis.spi.dto.LayerVO;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * SPI-01 图层适配器：成果图层注册、样式更新、显隐控制。
 *
 * <p>依据：详设 V1.0 §3.2 表 3-2 与 V1.2 §6.15 表 6-10。超时 3 秒；写操作不自动重试
 * （重复注册图层会得到 2006，业务侧无法区分「本来就存在」与「刚才重试造成的」）。</p>
 *
 * <h3>降级口径</h3>
 * 表 3-2 写的是「记录待补偿，方案物化标记失败」。因此本适配器<b>不抛异常</b>：
 * 注册失败返回 null，由调用方（P3/P4 的物化流程）把方案标记为「物化失败」并依赖补偿任务重试。
 * 若这里改成抛错，一次平台抖动会让整个归档事务回滚，用户看到的是「归档失败」，
 * 而不是「归档成功但图层待补偿」——后者才是可继续工作的状态。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgLayerSpiAdapter extends AbstractEmgSpiAdapter {

    private final ObjectProvider<ILayerSpi> layerSpiProvider;

    /**
     * 构造适配器。
     *
     * @param invoker              SPI 执行器
     * @param compensationRecorder 待补偿登记器
     * @param layerSpiProvider     平台图层契约实现，可缺失
     */
    public EmgLayerSpiAdapter(EmgSpiInvoker invoker, EmgCompensationRecorder compensationRecorder,
                              ObjectProvider<ILayerSpi> layerSpiProvider) {
        super(invoker, compensationRecorder);
        this.layerSpiProvider = layerSpiProvider;
    }

    /**
     * 注册成果图层。
     *
     * @param cmd 注册参数
     * @return 图层主键；平台不可用时返回 null 并登记待补偿
     */
    public Long registerLayer(LayerRegisterCmd cmd) {
        ILayerSpi spi = spiOrNull(layerSpiProvider);
        if (spi == null) {
            compensationRecorder.record(EmgSpiCallPolicy.LAYER.getSpiId(), "成果图层注册", "平台图层契约未装配");
            return null;
        }
        LayerVO vo = callOrFallback(EmgSpiCallPolicy.LAYER, false, "成果图层注册",
                () -> spi.registerLayer(cmd), () -> null);
        return vo == null ? null : vo.getLayerId();
    }

    /**
     * 更新图层样式。
     *
     * @param cmd 样式参数
     * @return 是否生效；平台不可用返回 false
     */
    public boolean updateStyle(LayerStyleCmd cmd) {
        ILayerSpi spi = spiOrNull(layerSpiProvider);
        if (spi == null) {
            compensationRecorder.record(EmgSpiCallPolicy.LAYER.getSpiId(), "图层样式更新", "平台图层契约未装配");
            return false;
        }
        Boolean result = callOrFallback(EmgSpiCallPolicy.LAYER, false, "图层样式更新",
                () -> spi.updateStyle(cmd), () -> Boolean.FALSE);
        return Boolean.TRUE.equals(result);
    }

    /**
     * 设置图层显隐。
     *
     * @param layerId 图层 ID
     * @param visible 是否可见
     * @return 是否生效；平台不可用返回 false
     */
    public boolean setVisible(Long layerId, Boolean visible) {
        ILayerSpi spi = spiOrNull(layerSpiProvider);
        if (spi == null) {
            compensationRecorder.record(EmgSpiCallPolicy.LAYER.getSpiId(), "图层显隐", "平台图层契约未装配");
            return false;
        }
        Boolean result = callOrFallback(EmgSpiCallPolicy.LAYER, false, "图层显隐",
                () -> spi.setVisible(layerId, visible), () -> Boolean.FALSE);
        return Boolean.TRUE.equals(result);
    }

    /**
     * 查询图层详情（只读，失败返回 null）。
     *
     * @param layerId 图层 ID
     * @return 图层视图；平台不可用返回 null
     */
    public LayerVO getLayer(Long layerId) {
        ILayerSpi spi = spiOrNull(layerSpiProvider);
        if (spi == null) {
            return null;
        }
        return callOrFallback(EmgSpiCallPolicy.LAYER, true, "图层详情查询",
                () -> spi.getLayer(layerId), () -> null);
    }
}
