package com.ruoyi.gis.spi;

import com.ruoyi.gis.spi.dto.*;
import com.ruoyi.gis.spi.exception.SpiException;

/**
 * 字典契约：读取平台字典项。
 *
 * <p>事件类型等公共字典复用平台字典，业务不重复维护。</p>
 *
 * <p>接口编号 SPI-12；约定超时 1 秒（V1.2 §6.15.2 表 6-10）。</p>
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
public interface IDictSpi {


    /**
     * 按类型读取字典项。
     *
     * @param dictType 字典类型，如 emg_event_type
     * @return 字典项列表，无数据时为空集合
     */
    java.util.List<DictItem> items(String dictType);
}
