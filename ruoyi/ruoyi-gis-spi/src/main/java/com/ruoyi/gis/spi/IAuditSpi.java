package com.ruoyi.gis.spi;

import com.ruoyi.gis.spi.dto.*;
import com.ruoyi.gis.spi.exception.SpiException;

/**
 * 审计契约：统一留痕。
 *
 * <p>发布、共享、导出等关键动作经本接口写平台审计，</p>
 * <p>业务留痕另存并哈希链（V1.3 §9.6.3）。</p>
 *
 * <p>接口编号 SPI-08；约定超时 1 秒（V1.2 §6.15.2 表 6-10）。</p>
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
public interface IAuditSpi {


    /**
     * 写一条审计事件。
     *
     * @param event 审计事件，禁止写入口令与完整坐标串
     * @throws SpiException 数据库异常（5001）
     */
    void record(AuditEvent event);
}
