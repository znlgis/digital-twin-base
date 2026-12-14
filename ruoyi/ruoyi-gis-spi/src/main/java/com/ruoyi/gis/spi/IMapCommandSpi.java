package com.ruoyi.gis.spi;

import com.ruoyi.gis.spi.dto.*;
import com.ruoyi.gis.spi.exception.SpiException;

/**
 * 地图指令契约：生成宿主页可执行的信封。
 *
 * <p>业务不直接操作地图，只生成指令由前端执行（V1.2 §7.4）。</p>
 *
 * <p>接口编号 SPI-11；约定超时 1 秒（V1.2 §6.15.2 表 6-10）。</p>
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
public interface IMapCommandSpi {


    /**
     * 生成视图定位指令。
     *
     * @param cmd 中心点、坐标系与缩放级别
     * @return 指令信封
     * @throws SpiException 坐标非法（2010）
     */
    MapCommand viewCommand(ViewCommandCmd cmd);

    /**
     * 生成要素高亮指令。
     *
     * @param cmd 图层、要素与时长
     * @return 指令信封
     */
    MapCommand highlightCommand(HighlightCommandCmd cmd);
}
