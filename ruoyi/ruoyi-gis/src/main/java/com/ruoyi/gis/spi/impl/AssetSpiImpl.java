package com.ruoyi.gis.spi.impl;

import com.ruoyi.gis.domain.GisDataAsset;
import com.ruoyi.gis.mapper.GisUploadMapper;
import com.ruoyi.gis.spi.IAssetSpi;
import com.ruoyi.gis.spi.dto.AssetUploadCmd;
import com.ruoyi.gis.spi.dto.AssetVO;
import com.ruoyi.gis.spi.exception.SpiErrorCode;
import com.ruoyi.gis.spi.exception.SpiException;
import com.ruoyi.gis.upload.UploadService;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * SPI-05 资产契约实现。
 *
 * <p>复用 {@link UploadService#upload} 的完整校验链（扩展名白名单、大小、MD5 去重、
 * ZIP 结构与文件头），不另写一套上传逻辑——否则 SPI 成为绕过上传安全的缺口（V1.2 §9.4）。</p>
 *
 * @author 项目实施组
 */
@Service
public class AssetSpiImpl implements IAssetSpi {

    private final UploadService uploadService;
    private final GisUploadMapper uploadMapper;

    public AssetSpiImpl(UploadService uploadService, GisUploadMapper uploadMapper) {
        this.uploadService = uploadService;
        this.uploadMapper = uploadMapper;
    }

    @Override
    public AssetVO upload(AssetUploadCmd cmd) {
        MultipartFile file = new ByteArrayMultipartFile(cmd.getFileName(), cmd.getContentType(), cmd.getContent());
        UploadService.UploadResult result = SpiExceptionMapper.call(
                () -> uploadService.upload(file, cmd.getBizTag(), "spi"));
        return new AssetVO(result.getAssetId(), result.getAssetName(), result.getFileSize(),
                "/profile/upload/" + result.getAssetId(), cmd.getContentType());
    }

    @Override
    public byte[] open(Long assetId) {
        GisDataAsset asset = SpiExceptionMapper.call(() -> uploadMapper.selectAssetById(assetId));
        if (asset == null) {
            return null;
        }
        try {
            String path = asset.getStoragePath();
            if (path == null || path.isBlank()) {
                return null;
            }
            return java.nio.file.Files.readAllBytes(java.nio.file.Path.of(path));
        } catch (java.io.IOException e) {
            throw new SpiException(SpiErrorCode.INTERNAL_ERROR, "资产读取失败：" + e.getMessage());
        }
    }

    @Override
    public String url(Long assetId) {
        GisDataAsset asset = SpiExceptionMapper.call(() -> uploadMapper.selectAssetById(assetId));
        if (asset == null) {
            return null;
        }
        return "/profile/upload/" + assetId;
    }

    /**
     * 内存 MultipartFile：SPI 入参是 byte[]，Spring 的 MultipartFile 是接口，这里做最小适配。
     *
     * <p>不用 MockMultipartFile：它只在 test scope，生产代码不可用。</p>
     */
    private static final class ByteArrayMultipartFile implements MultipartFile {
        private final String name;
        private final String contentType;
        private final byte[] content;

        ByteArrayMultipartFile(String name, String contentType, byte[] content) {
            this.name = name == null ? "asset.bin" : name;
            this.contentType = contentType;
            this.content = content == null ? new byte[0] : content;
        }

        @Override
        public String getName() { return "file"; }

        @Override
        public String getOriginalFilename() { return name; }

        @Override
        public String getContentType() { return contentType; }

        @Override
        public boolean isEmpty() { return content.length == 0; }

        @Override
        public long getSize() { return content.length; }

        @Override
        public byte[] getBytes() { return content.clone(); }

        @Override
        public java.io.InputStream getInputStream() { return new java.io.ByteArrayInputStream(content); }

        @Override
        public void transferTo(java.io.File dest) throws java.io.IOException {
            java.nio.file.Files.write(dest.toPath(), content);
        }
    }
}