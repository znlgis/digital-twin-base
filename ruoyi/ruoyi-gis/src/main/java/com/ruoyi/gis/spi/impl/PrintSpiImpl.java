package com.ruoyi.gis.spi.impl;

import com.ruoyi.gis.domain.GisExportRecord;
import com.ruoyi.gis.service.GisPrintService;
import com.ruoyi.gis.spi.IPrintSpi;
import com.ruoyi.gis.spi.dto.AssetVO;
import com.ruoyi.gis.spi.dto.PrintRequest;
import com.ruoyi.gis.spi.exception.SpiErrorCode;
import com.ruoyi.gis.spi.exception.SpiException;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * SPI-07 出图契约实现。
 *
 * <p><b>能力边界（如实说明）</b>：平台的出图渲染在前端（GeoLibre Print Layout），
 * 服务端只负责把前端渲染好的画面归档成资产。因此本实现要求调用方在
 * {@code options.imageBase64} 里给出已渲染的画面，否则抛 5001 并提示——
 * 不做“假渲染”（用空白模板生成一张图），那会让业务以为出图成功了。</p>
 *
 * @author 项目实施组
 */
@Service
public class PrintSpiImpl implements IPrintSpi {

    private final GisPrintService printService;

    public PrintSpiImpl(GisPrintService printService) {
        this.printService = printService;
    }

    @Override
    public AssetVO render(PrintRequest request) {
        Map<String, Object> options = request.getOptions();
        Object image = options.get("imageBase64");
        if (!(image instanceof String base64) || base64.isBlank()) {
            throw new SpiException(SpiErrorCode.INTERNAL_ERROR,
                    "服务端不渲染图面：请在 options.imageBase64 传入前端已渲染的画面，或改用前端出图");
        }
        String format = request.getFormat() == null ? "PNG" : request.getFormat().toUpperCase(java.util.Locale.ROOT);
        String fileName = (request.getTitle() == null ? "export" : request.getTitle()) + "." + format.toLowerCase(java.util.Locale.ROOT);
        String paramsJson = com.alibaba.fastjson2.JSON.toJSONString(options);
        GisExportRecord record = SpiExceptionMapper.call(() ->
                printService.archiveImage(fileName, base64, paramsJson, "spi"));
        return new AssetVO(record.getExportId(), record.getFileName(), record.getFileSize(),
                record.getStoragePath(), "image/" + format.toLowerCase(java.util.Locale.ROOT));
    }
}