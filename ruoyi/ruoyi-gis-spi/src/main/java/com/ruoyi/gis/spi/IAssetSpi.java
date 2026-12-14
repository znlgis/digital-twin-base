package com.ruoyi.gis.spi;

import com.ruoyi.gis.spi.dto.*;
import com.ruoyi.gis.spi.exception.SpiException;

/**
 * 资产契约：上传、读取、访问地址。
 *
 * <p>图标、缩略图、导出包统一走本接口落平台对象存储，</p>
 * <p>业务库只存 asset_id（V1.3 §9.6.4）。</p>
 *
 * <p>接口编号 SPI-05；约定超时 30 秒（V1.2 §6.15.2 表 6-10）。</p>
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
public interface IAssetSpi {


    /**
     * 上传资产。
     *
     * @param cmd 文件名、内容与业务标记
     * @return 资产视图对象
     * @throws SpiException 内容非法（2010）或数据库异常（5001）
     */
    AssetVO upload(AssetUploadCmd cmd);

    /**
     * 读取资产内容。
     *
     * @param assetId 资产 ID
     * @return 文件字节，不存在时返回 null
     * @throws SpiException 数据库异常（5001）
     */
    byte[] open(Long assetId);

    /**
     * 获取资产访问地址。
     *
     * @param assetId 资产 ID
     * @return 相对路径地址，不存在时返回 null
     */
    String url(Long assetId);
}
