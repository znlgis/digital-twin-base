package com.ruoyi.gis.spi.impl;

import com.ruoyi.gis.spi.IAuditSpi;
import com.ruoyi.gis.spi.dto.AuditEvent;
import com.ruoyi.system.domain.SysOperLog;
import com.ruoyi.system.service.ISysOperLogService;
import org.springframework.stereotype.Service;

import java.util.Date;

/**
 * SPI-08 审计契约实现。
 *
 * <p>写入 RuoYi 统一操作日志（{@code sys_oper_log}），与平台自身的 @Log 注解落到同一张表，
 * 便于按操作人、时间、模块统一检索（V1.3 §9.6.3）。</p>
 *
 * <p>业务留痕（emg_plot_log）另存并做哈希链，本接口只负责平台侧审计。</p>
 *
 * @author 项目实施组
 */
@Service
public class AuditSpiImpl implements IAuditSpi {

    private final ISysOperLogService operLogService;

    public AuditSpiImpl(ISysOperLogService operLogService) {
        this.operLogService = operLogService;
    }

    @Override
    public void record(AuditEvent event) {
        SysOperLog log = new SysOperLog();
        log.setTitle(event.getModule());
        log.setBusinessType(0);
        log.setMethod("spi." + event.getAction());
        log.setOperName(event.getUserId() == null ? "spi" : String.valueOf(event.getUserId()));
        log.setOperUrl(event.getTargetType() == null ? "" : event.getTargetType());
        log.setOperParam(event.getDetail());
        log.setStatus(0);
        log.setOperTime(new Date());
        SpiExceptionMapper.call(() -> {
            operLogService.insertOperlog(log);
            return Boolean.TRUE;
        });
    }
}
