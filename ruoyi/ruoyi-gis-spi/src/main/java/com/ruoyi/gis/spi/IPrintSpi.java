package com.ruoyi.gis.spi;

import com.ruoyi.gis.spi.dto.*;
import com.ruoyi.gis.spi.exception.SpiException;

/**
 * 出图契约：渲染专题图与截图。
 *
 * <p>方案出图与汇报材料走本接口。</p>
 *
 * <p>接口编号 SPI-07；约定超时 30 秒（V1.2 §6.15.2 表 6-10）。</p>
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
public interface IPrintSpi {


    /**
     * 渲染出图。
     *
     * @param request 模板、视图与输出格式
     * @return 资产视图对象（产物文件）
     * @throws SpiException 模板不存在（2007）或渲染失败（5001）
     */
    AssetVO render(PrintRequest request);
}
