package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.log.EmgCompensationRecorder;
import com.ruoyi.gis.spi.IAssetSpi;
import com.ruoyi.gis.spi.dto.AssetUploadCmd;
import com.ruoyi.gis.spi.dto.AssetVO;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * SPI-05 资产适配器：图标、缩略图、导出包落平台对象存储。
 *
 * <p>依据：表 3-2——超时 10 秒、失败「转本地暂存并异步补传」。B0 的降级动作是：
 * 上传失败返回 null 并登记待补偿；调用方（P2 图标域）把文件暂存本地目录并留待补传。
 * 之所以不在这里顺手写本地文件：适配器不该知道存储路径与生命周期，那是业务侧的事。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgAssetSpiAdapter extends AbstractEmgSpiAdapter {

    private final ObjectProvider<IAssetSpi> assetSpiProvider;

    /**
     * 构造适配器。
     *
     * @param invoker              SPI 执行器
     * @param compensationRecorder 待补偿登记器
     * @param assetSpiProvider     平台资产契约实现，可缺失
     */
    public EmgAssetSpiAdapter(EmgSpiInvoker invoker, EmgCompensationRecorder compensationRecorder,
                              ObjectProvider<IAssetSpi> assetSpiProvider) {
        super(invoker, compensationRecorder);
        this.assetSpiProvider = assetSpiProvider;
    }

    /**
     * 上传资产。
     *
     * @param cmd 上传参数
     * @return 资产视图；平台不可用返回 null（调用方应本地暂存并稍后补传）
     */
    public AssetVO upload(AssetUploadCmd cmd) {
        IAssetSpi spi = spiOrNull(assetSpiProvider);
        if (spi == null) {
            compensationRecorder.record(EmgSpiCallPolicy.ASSET.getSpiId(), "资产上传", "平台资产契约未装配");
            return null;
        }
        return callOrFallback(EmgSpiCallPolicy.ASSET, false, "资产上传",
                () -> spi.upload(cmd), () -> null);
    }

    /**
     * 读取资产内容。
     *
     * @param assetId 资产 ID
     * @return 文件字节；不存在或平台不可用返回 null
     */
    public byte[] open(Long assetId) {
        IAssetSpi spi = spiOrNull(assetSpiProvider);
        if (spi == null) {
            return null;
        }
        return callOrFallback(EmgSpiCallPolicy.ASSET, true, "资产读取",
                () -> spi.open(assetId), () -> null);
    }

    /**
     * 取资产访问地址。
     *
     * @param assetId 资产 ID
     * @return 相对地址；不存在或平台不可用返回 null
     */
    public String url(Long assetId) {
        IAssetSpi spi = spiOrNull(assetSpiProvider);
        if (spi == null) {
            return null;
        }
        return callOrFallback(EmgSpiCallPolicy.ASSET, true, "资产地址查询",
                () -> spi.url(assetId), () -> null);
    }
}
