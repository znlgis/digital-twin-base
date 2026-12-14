package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.log.EmgCompensationRecorder;
import com.ruoyi.gis.spi.IMapCommandSpi;
import com.ruoyi.gis.spi.dto.HighlightCommandCmd;
import com.ruoyi.gis.spi.dto.MapCommand;
import com.ruoyi.gis.spi.dto.ViewCommandCmd;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * SPI-11 地图指令适配器。
 *
 * <p>依据：表 3-2——超时 1 秒、不重试、失败「前端忽略指令，不阻断标绘」。
 * 地图指令是纯展示能力：定位失败、高亮失败都不应该让用户的标绘操作失败，
 * 因此失败返回 null，由前端静默忽略（前端本来就要处理「没有指令」的分支）。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgMapCommandSpiAdapter extends AbstractEmgSpiAdapter {

    private final ObjectProvider<IMapCommandSpi> mapCommandSpiProvider;

    /**
     * 构造适配器。
     *
     * @param invoker               SPI 执行器
     * @param compensationRecorder  待补偿登记器
     * @param mapCommandSpiProvider 平台地图指令契约实现，可缺失
     */
    public EmgMapCommandSpiAdapter(EmgSpiInvoker invoker, EmgCompensationRecorder compensationRecorder,
                                   ObjectProvider<IMapCommandSpi> mapCommandSpiProvider) {
        super(invoker, compensationRecorder);
        this.mapCommandSpiProvider = mapCommandSpiProvider;
    }

    /**
     * 生成视图定位指令。
     *
     * @param cmd 定位参数
     * @return 指令信封；平台不可用返回 null
     */
    public MapCommand viewCommand(ViewCommandCmd cmd) {
        IMapCommandSpi spi = spiOrNull(mapCommandSpiProvider);
        if (spi == null) {
            return null;
        }
        return callOrFallback(EmgSpiCallPolicy.MAP_COMMAND, true, "地图定位指令",
                () -> spi.viewCommand(cmd), () -> null);
    }

    /**
     * 生成要素高亮指令。
     *
     * @param cmd 高亮参数
     * @return 指令信封；平台不可用返回 null
     */
    public MapCommand highlightCommand(HighlightCommandCmd cmd) {
        IMapCommandSpi spi = spiOrNull(mapCommandSpiProvider);
        if (spi == null) {
            return null;
        }
        return callOrFallback(EmgSpiCallPolicy.MAP_COMMAND, true, "地图高亮指令",
                () -> spi.highlightCommand(cmd), () -> null);
    }
}
