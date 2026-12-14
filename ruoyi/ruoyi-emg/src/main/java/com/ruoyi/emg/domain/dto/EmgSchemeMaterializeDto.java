package com.ruoyi.emg.domain.dto;

/**
 * 方案物化入参（E711，详设表 6-15）。
 *
 * <p>layerId 可空：为空时走 SPI-01 注册新图层；非空时复用已有图层（只写要素）。
 * 重试场景必须能复用：详设 §8.6 末段要求「避免重复创建图层」，
 * 若每次重试都新建，失败几次就会在平台图层目录里堆出几个半成品图层。</p>
 *
 * @param layerName 目标图层名称（注册时必填）
 * @param layerId   已有图层 ID，可空
 * @author 项目实施组
 */
public record EmgSchemeMaterializeDto(String layerName, Long layerId) {
}
