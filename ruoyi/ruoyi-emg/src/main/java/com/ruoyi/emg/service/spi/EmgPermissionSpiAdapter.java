package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.log.EmgCompensationRecorder;
import com.ruoyi.gis.spi.IPermissionSpi;
import com.ruoyi.gis.spi.dto.LayerPermissionQuery;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * SPI-10 图层数据权限适配器。
 *
 * <p>依据：表 3-2——超时 2 秒、只读重试 1 次、失败「按最小权限拒绝」。
 * 最小权限拒绝是安全类接口的默认口径：判定不出来就当作无权限，
 * 绝不能因为平台抖动而放行（V1.2 §9.10 明确平台侧判定是最终防线）。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgPermissionSpiAdapter extends AbstractEmgSpiAdapter {

    private final ObjectProvider<IPermissionSpi> permissionSpiProvider;

    /**
     * 构造适配器。
     *
     * @param invoker               SPI 执行器
     * @param compensationRecorder  待补偿登记器
     * @param permissionSpiProvider 平台权限契约实现，可缺失
     */
    public EmgPermissionSpiAdapter(EmgSpiInvoker invoker, EmgCompensationRecorder compensationRecorder,
                                   ObjectProvider<IPermissionSpi> permissionSpiProvider) {
        super(invoker, compensationRecorder);
        this.permissionSpiProvider = permissionSpiProvider;
    }

    /**
     * 判定可读。
     *
     * @param userId  用户 ID
     * @param layerId 图层 ID
     * @return 可读返回 true；平台不可用返回 false
     */
    public boolean canRead(Long userId, Long layerId) {
        IPermissionSpi spi = spiOrNull(permissionSpiProvider);
        if (spi == null) {
            return false;
        }
        Boolean result = callOrFallback(EmgSpiCallPolicy.PERMISSION, true, "图层可读判定",
                () -> spi.canRead(userId, layerId), () -> Boolean.FALSE);
        return Boolean.TRUE.equals(result);
    }

    /**
     * 判定可写。
     *
     * @param userId  用户 ID
     * @param layerId 图层 ID
     * @return 可写返回 true；平台不可用返回 false
     */
    public boolean canWrite(Long userId, Long layerId) {
        IPermissionSpi spi = spiOrNull(permissionSpiProvider);
        if (spi == null) {
            return false;
        }
        Boolean result = callOrFallback(EmgSpiCallPolicy.PERMISSION, true, "图层可写判定",
                () -> spi.canWrite(userId, layerId), () -> Boolean.FALSE);
        return Boolean.TRUE.equals(result);
    }

    /**
     * 批量过滤可读图层。
     *
     * @param query 用户与候选图层
     * @return 可读图层集合；平台不可用返回空集合（等价于全部不可读）
     */
    public List<Long> filterLayerIds(LayerPermissionQuery query) {
        IPermissionSpi spi = spiOrNull(permissionSpiProvider);
        if (spi == null) {
            return List.of();
        }
        return callOrFallback(EmgSpiCallPolicy.PERMISSION, true, "图层可读批量过滤",
                () -> spi.filterLayerIds(query), List::of);
    }
}
