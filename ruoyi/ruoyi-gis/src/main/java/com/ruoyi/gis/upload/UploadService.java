package com.ruoyi.gis.upload;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisDataAsset;
import com.ruoyi.gis.domain.GisUploadChunk;
import com.ruoyi.gis.mapper.GisUploadMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 上传服务（API-201 ~ API-204）。
 *
 * <p>依据：详细设计 §9.4（上传校验链）、§6.6（分片上传）。</p>
 *
 * <h3>八步校验链（§9.4 表 9-5）</h3>
 * 任一步失败立即返回，<b>不把危险文件落盘后再检查</b>：
 * <ol>
 *   <li>扩展名白名单 → 1002</li>
 *   <li>文件大小（声明与实际双重校验）→ 1003</li>
 *   <li>文件名规范化（服务端重命名）→ 1001</li>
 *   <li>魔数校验（zip/tif/ifc）→ 2019</li>
 *   <li>解压炸弹防护（{@link ZipGuard}）→ 2013</li>
 *   <li>结构校验（SHP 四件套等）→ 2001</li>
 *   <li>病毒扫描（可选，预留）</li>
 *   <li>落盘：{@code /data/assets/yyyy/MM/{assetId}/}，随机文件名</li>
 * </ol>
 *
 * <h3>【上传纪律】</h3>
 * 文件一律以服务端生成的随机名落盘，原始文件名只存数据库。
 * 任何情况下不得用用户提供的文件名拼接路径，否则存在路径穿越与覆盖风险。
 *
 * @author 项目实施组
 */
@Service
public class UploadService {

    private static final Logger log = LoggerFactory.getLogger(UploadService.class);

    /** 默认扩展名白名单 */
    private static final List<String> DEFAULT_ALLOWED = List.of(
            "zip", "shp", "shx", "dbf", "prj", "cpg", "geojson", "json", "gpkg", "gdb",
            "dxf", "dwg", "ifc", "tif", "tiff", "img", "jp2",
            "osgb", "b3dm", "las", "laz", "csv", "txt");

    /** 单文件默认上限 2GB */
    private static final long DEFAULT_MAX_SIZE = 2L * 1024 * 1024 * 1024;

    /** 分片上传有效期 72 小时（§6.6） */
    private static final long CHUNK_EXPIRE_HOURS = 72L;

    private final GisUploadMapper uploadMapper;
    private final ZipGuard zipGuard;

    @Value("${gis.data.root:/data}")
    private String dataRoot;

    @Value("${gis.upload.chunk-size:8388608}")
    private long defaultChunkSize;

    @Value("${gis.upload.max-size:2147483648}")
    private long maxFileSize;

    public UploadService(GisUploadMapper uploadMapper, ZipGuard zipGuard) {
        this.uploadMapper = uploadMapper;
        this.zipGuard = zipGuard;
    }

    /**
     * 上传结果。
     */
    public static class UploadResult {
        private Long assetId;
        private String assetName;
        private String assetType;
        private long fileSize;
        private String fileMd5;
        /** 是否命中去重（同一 MD5 已存在） */
        private boolean reused;

        public Long getAssetId() { return assetId; }
        public void setAssetId(Long assetId) { this.assetId = assetId; }
        public String getAssetName() { return assetName; }
        public void setAssetName(String assetName) { this.assetName = assetName; }
        public String getAssetType() { return assetType; }
        public void setAssetType(String assetType) { this.assetType = assetType; }
        public long getFileSize() { return fileSize; }
        public void setFileSize(long fileSize) { this.fileSize = fileSize; }
        public String getFileMd5() { return fileMd5; }
        public void setFileMd5(String fileMd5) { this.fileMd5 = fileMd5; }
        public boolean isReused() { return reused; }
        public void setReused(boolean reused) { this.reused = reused; }
    }

    /**
     * 单文件上传（API-201）。
     *
     * @param file     上传文件
     * @param assetType 资产类型（SHP / CAD / ORTHO / IFC …，可选，按扩展名推断）
     * @param uploadBy  上传人
     * @return 上传结果
     */
    @DataSource(DataSourceType.SLAVE)
    public UploadResult upload(MultipartFile file, String assetType, String uploadBy) {
        // 1) 基本校验
        if (file == null || file.isEmpty()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "上传文件为空");
        }
        String originalName = file.getOriginalFilename();
        String safeName = normalizeFileName(originalName);
        String ext = extensionOf(safeName);

        // 1) 扩展名白名单
        if (!DEFAULT_ALLOWED.contains(ext)) {
            throw new GisBizException(GisErrorCode.UNSUPPORTED_FORMAT,
                    "不支持的文件格式：." + ext + "（白名单：" + String.join(",", DEFAULT_ALLOWED) + "）");
        }

        // 2) 大小校验（声明 + 实际）
        long size = file.getSize();
        if (size <= 0) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "文件大小为 0");
        }
        if (size > maxFileSize) {
            throw new GisBizException(GisErrorCode.FILE_TOO_LARGE,
                    "文件超出大小限制（" + maxFileSize / 1024 / 1024 + "MB）");
        }

        // 先写临时文件（后续校验需要读字节）
        Path temp = null;
        try {
            temp = Files.createTempFile("upload-", "." + ext);
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, temp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            long actualSize = Files.size(temp);
            if (actualSize != size) {
                throw new GisBizException(GisErrorCode.FILE_INTEGRITY_FAILED,
                        "文件大小不一致（声明 " + size + "，实际 " + actualSize + "）");
            }

            // 4) 魔数校验
            assertMagic(temp, ext);

            // 5) 解压炸弹防护
            if ("zip".equals(ext)) {
                zipGuard.check(temp);
            }

            // 6) 结构校验（SHP 必须在 zip 内，此处只做轻量结构判断）
            assertStructure(temp, ext);

            // MD5 计算 + 去重
            String md5 = md5Of(temp);
            GisDataAsset existing = uploadMapper.selectAssetByMd5(md5);
            if (existing != null) {
                log.info("命中资产去重：md5={} -> assetId={}", md5, existing.getAssetId());
                UploadResult r = new UploadResult();
                r.setAssetId(existing.getAssetId());
                r.setAssetName(existing.getAssetName());
                r.setAssetType(existing.getAssetType());
                r.setFileSize(existing.getFileSize() == null ? size : existing.getFileSize());
                r.setFileMd5(md5);
                r.setReused(true);
                return r;
            }

            // 8) 落盘：/data/assets/yyyy/MM/{assetId}/随机名
            String inferredType = assetType != null && !assetType.isBlank()
                    ? assetType : inferAssetType(ext);
            GisDataAsset asset = new GisDataAsset();
            asset.setAssetName(safeName);
            asset.setAssetType(inferredType);
            asset.setFileSize(size);
            asset.setFileMd5(md5);
            asset.setUploadBy(uploadBy);
            asset.setMetaJson("{}");
            // 先占位拿 assetId（storagePath 稍后回填）
            asset.setStoragePath("pending");
            uploadMapper.insertAsset(asset);

            String relative = "assets/" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy/MM"))
                    + "/" + asset.getAssetId() + "/" + UUID.randomUUID() + "." + ext;
            Path target = Path.of(dataRoot).resolve(relative);
            Files.createDirectories(target.getParent());
            Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            temp = null;

            // 回填 storage_path（相对 /data，§1.4.2 不存绝对路径）
            GisDataAsset update = new GisDataAsset();
            update.setAssetId(asset.getAssetId());
            update.setStoragePath(relative);
            update.setFileSize(size);
            update.setFileMd5(md5);
            uploadMapper.updateAssetStorage(update);

            UploadResult result = new UploadResult();
            result.setAssetId(asset.getAssetId());
            result.setAssetName(safeName);
            result.setAssetType(inferredType);
            result.setFileSize(size);
            result.setFileMd5(md5);
            log.info("上传完成：{} -> assetId={}（{} 字节，md5={}）", safeName, asset.getAssetId(), size, md5);
            return result;
        } catch (IOException e) {
            throw new GisBizException(GisErrorCode.TASK_EXECUTE_FAILED,
                    "文件保存失败：" + e.getMessage(), e);
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // 清理失败不影响主流程
                }
            }
        }
    }

    /**
     * 分片上传初始化（API-202）。
     *
     * @param fileName  原始文件名
     * @param fileSize  文件总大小
     * @param chunkSize 分片大小（空则用默认 8MB）
     * @param fileMd5   文件 MD5（可空，合并时校验）
     * @param uploadBy  上传人
     * @return 分片会话
     */
    @DataSource(DataSourceType.SLAVE)
    public GisUploadChunk initChunk(String fileName, long fileSize, Long chunkSize,
                                    String fileMd5, String uploadBy) {
        if (fileSize <= 0) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "fileSize 必须大于 0");
        }
        if (fileSize > maxFileSize) {
            throw new GisBizException(GisErrorCode.FILE_TOO_LARGE,
                    "文件超出大小限制（" + maxFileSize / 1024 / 1024 + "MB）");
        }
        String safeName = normalizeFileName(fileName);
        String ext = extensionOf(safeName);
        if (!DEFAULT_ALLOWED.contains(ext)) {
            throw new GisBizException(GisErrorCode.UNSUPPORTED_FORMAT, "不支持的文件格式：." + ext);
        }
        long cs = chunkSize == null || chunkSize <= 0 ? defaultChunkSize : chunkSize;
        if (cs < 64 * 1024) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "分片大小不能小于 64KB");
        }
        int total = (int) ((fileSize + cs - 1) / cs);

        GisUploadChunk chunk = new GisUploadChunk();
        chunk.setUploadId("up_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        chunk.setFileName(safeName);
        chunk.setFileSize(fileSize);
        chunk.setChunkSize((int) cs);
        chunk.setChunkTotal(total);
        chunk.setChunkDone(0);
        chunk.setChunkBitmap("0".repeat(total));
        chunk.setFileMd5(fileMd5);
        chunk.setStatus("INIT");
        chunk.setCreateBy(uploadBy);
        chunk.setExpireTime(new java.util.Date(System.currentTimeMillis() + CHUNK_EXPIRE_HOURS * 3600_000L));
        uploadMapper.insertChunk(chunk);

        // 创建分片临时目录
        try {
            Files.createDirectories(chunkDir(chunk.getUploadId()));
        } catch (IOException e) {
            throw new GisBizException(GisErrorCode.TASK_EXECUTE_FAILED,
                    "创建分片目录失败：" + e.getMessage(), e);
        }
        log.info("分片上传初始化：{} -> uploadId={}，{} 片 × {} 字节", safeName,
                chunk.getUploadId(), total, cs);
        return chunk;
    }

    /**
     * 上传单个分片（API-203）。
     *
     * @param uploadId   上传 ID
     * @param chunkIndex 分片索引（0 基）
     * @param file       分片数据
     * @return 更新后的会话
     */
    @DataSource(DataSourceType.SLAVE)
    public GisUploadChunk uploadChunk(String uploadId, int chunkIndex, MultipartFile file) {
        GisUploadChunk chunk = uploadMapper.selectChunkById(uploadId);
        if (chunk == null) {
            throw new GisBizException(GisErrorCode.CHUNK_MISSING, "上传会话不存在：" + uploadId);
        }
        if ("DONE".equals(chunk.getStatus())) {
            throw new GisBizException(GisErrorCode.TASK_STATE_ILLEGAL, "该上传已完成，请勿重复上传");
        }
        if (chunkIndex < 0 || chunkIndex >= chunk.getChunkTotal()) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID,
                    "分片索引越界：0.." + (chunk.getChunkTotal() - 1));
        }
        if (file == null || file.isEmpty()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "分片数据为空");
        }
        try {
            Path dir = chunkDir(uploadId);
            Files.createDirectories(dir);
            Path part = dir.resolve(chunkIndex + ".part");
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, part, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            // 更新位图与已完成数
            char[] bitmap = chunk.getChunkBitmap().toCharArray();
            boolean newly = bitmap[chunkIndex] != '1';
            bitmap[chunkIndex] = '1';
            chunk.setChunkBitmap(new String(bitmap));
            chunk.setChunkDone(newly ? chunk.getChunkDone() + 1 : chunk.getChunkDone());
            chunk.setStatus("UPLOADING");
            uploadMapper.updateChunk(chunk);
            return chunk;
        } catch (IOException e) {
            throw new GisBizException(GisErrorCode.TASK_EXECUTE_FAILED,
                    "分片保存失败：" + e.getMessage(), e);
        }
    }

    /**
     * 合并分片（API-204）。
     *
     * @param uploadId 上传 ID
     * @param fileMd5  文件 MD5（提供则校验完整性）
     * @param uploadBy 上传人
     * @return 资产
     */
    @DataSource(DataSourceType.SLAVE)
    public UploadResult mergeChunks(String uploadId, String fileMd5, String uploadBy) {
        GisUploadChunk chunk = uploadMapper.selectChunkById(uploadId);
        if (chunk == null) {
            throw new GisBizException(GisErrorCode.CHUNK_MISSING, "上传会话不存在：" + uploadId);
        }
        // 合并前校验分片完整性（§6.6：分片缺失报 2020）
        if (chunk.getChunkBitmap().contains("0")) {
            throw new GisBizException(GisErrorCode.CHUNK_MISSING,
                    "分片缺失，已完成 " + chunk.getChunkDone() + "/" + chunk.getChunkTotal()
                            + "，请续传后再合并");
        }
        chunk.setStatus("MERGING");
        uploadMapper.updateChunk(chunk);

        String safeName = chunk.getFileName();
        String ext = extensionOf(safeName);
        Path merged = null;
        try {
            Path dir = chunkDir(uploadId);
            merged = Files.createTempFile("merged-", "." + ext);
            try (OutputStream out = Files.newOutputStream(merged, StandardOpenOption.TRUNCATE_EXISTING)) {
                for (int i = 0; i < chunk.getChunkTotal(); i++) {
                    Files.copy(dir.resolve(i + ".part"), out);
                }
            }
            long actual = Files.size(merged);
            if (actual != chunk.getFileSize()) {
                throw new GisBizException(GisErrorCode.FILE_INTEGRITY_FAILED,
                        "合并后大小不符（声明 " + chunk.getFileSize() + "，实际 " + actual + "）");
            }
            String md5 = md5Of(merged);
            if (fileMd5 != null && !fileMd5.isBlank() && !fileMd5.equalsIgnoreCase(md5)) {
                throw new GisBizException(GisErrorCode.FILE_INTEGRITY_FAILED,
                        "文件 MD5 校验失败（客户端 " + fileMd5 + "，服务端 " + md5 + "）");
            }

            // 去重
            GisDataAsset existing = uploadMapper.selectAssetByMd5(md5);
            if (existing != null) {
                uploadMapper.finishChunk(uploadId, "DONE", existing.getStoragePath());
                cleanupChunkDir(uploadId);
                UploadResult r = new UploadResult();
                r.setAssetId(existing.getAssetId());
                r.setAssetName(existing.getAssetName());
                r.setAssetType(existing.getAssetType());
                r.setFileSize(existing.getFileSize() == null ? actual : existing.getFileSize());
                r.setFileMd5(md5);
                r.setReused(true);
                return r;
            }

            GisDataAsset asset = new GisDataAsset();
            asset.setAssetName(safeName);
            asset.setAssetType(inferAssetType(ext));
            asset.setFileSize(actual);
            asset.setFileMd5(md5);
            asset.setUploadBy(uploadBy);
            asset.setMetaJson("{}");
            asset.setStoragePath("pending");
            uploadMapper.insertAsset(asset);

            String relative = "assets/" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy/MM"))
                    + "/" + asset.getAssetId() + "/" + UUID.randomUUID() + "." + ext;
            Path target = Path.of(dataRoot).resolve(relative);
            Files.createDirectories(target.getParent());
            Files.move(merged, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            merged = null;

            GisDataAsset update = new GisDataAsset();
            update.setAssetId(asset.getAssetId());
            update.setStoragePath(relative);
            uploadMapper.updateAssetStorage(update);
            uploadMapper.finishChunk(uploadId, "DONE", relative);
            cleanupChunkDir(uploadId);

            UploadResult result = new UploadResult();
            result.setAssetId(asset.getAssetId());
            result.setAssetName(safeName);
            result.setAssetType(asset.getAssetType());
            result.setFileSize(actual);
            result.setFileMd5(md5);
            log.info("分片合并完成：{} -> assetId={}（{} 字节）", safeName, asset.getAssetId(), actual);
            return result;
        } catch (IOException e) {
            uploadMapper.finishChunk(uploadId, "FAILED", null);
            throw new GisBizException(GisErrorCode.TASK_EXECUTE_FAILED,
                    "分片合并失败：" + e.getMessage(), e);
        } finally {
            if (merged != null) {
                try {
                    Files.deleteIfExists(merged);
                } catch (IOException ignored) {
                    // 忽略
                }
            }
        }
    }

    /* ------------------------------------------------------------ 内部方法 */

    /**
     * 规范化文件名：只取文件名部分，去除路径分隔符与危险字符。
     *
     * <p>§9.4 第 3 步：防路径穿越。用户提供的文件名只用于展示与扩展名提取，
     * <b>绝不用于拼接落盘路径</b>。</p>
     *
     * @param original 原始名
     * @return 规范化后的展示名
     */
    String normalizeFileName(String original) {
        if (original == null || original.isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "文件名为空");
        }
        // 取最后一段（去掉路径）
        String name = original.replace("\\", "/");
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\x00-\\x1f\\\\:*?\"<>|]", "_").trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "非法文件名：" + original);
        }
        return name;
    }

    /**
     * 取小写扩展名。
     *
     * @param name 文件名
     * @return 扩展名（不含点）；无扩展名返回空串
     */
    String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * 魔数校验（§9.4 第 4 步）。
     *
     * @param file 文件
     * @param ext  扩展名
     */
    void assertMagic(Path file, String ext) {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] head = in.readNBytes(16);
            if ("zip".equals(ext)) {
                if (head.length < 4 || head[0] != 'P' || head[1] != 'K') {
                    throw new GisBizException(GisErrorCode.FILE_INTEGRITY_FAILED,
                            "文件头不是合法 ZIP（魔数校验失败）");
                }
            } else if ("tif".equals(ext) || "tiff".equals(ext)) {
                boolean le = head.length >= 4 && (head[0] & 0xFF) == 0x49 && (head[1] & 0xFF) == 0x49
                        && (head[2] & 0xFF) == 0x2A && head[3] == 0;
                boolean be = head.length >= 4 && (head[0] & 0xFF) == 0x4D && (head[1] & 0xFF) == 0x4D
                        && head[2] == 0 && (head[3] & 0xFF) == 0x2A;
                if (!le && !be) {
                    throw new GisBizException(GisErrorCode.FILE_INTEGRITY_FAILED,
                            "文件头不是合法 TIFF（魔数校验失败）");
                }
            } else if ("ifc".equals(ext)) {
                String s = new String(head, java.nio.charset.StandardCharsets.US_ASCII);
                if (!s.startsWith("ISO-10303-21")) {
                    throw new GisBizException(GisErrorCode.FILE_INTEGRITY_FAILED,
                            "文件头不是合法 IFC（缺少 ISO-10303-21 标识）");
                }
            }
        } catch (IOException e) {
            throw new GisBizException(GisErrorCode.FILE_INTEGRITY_FAILED,
                    "读取文件头失败：" + e.getMessage(), e);
        }
    }

    /**
     * 结构校验（§9.4 第 6 步）。
     *
     * <p>P105 只做轻量判断：SHP 必须打包为 zip（单个 .shp 缺 .dbf/.shx 无法使用），
     * 影像与 CAD 的结构校验由各自的解析服务（API-301/303/305）负责。</p>
     *
     * @param file 文件
     * @param ext  扩展名
     */
    void assertStructure(Path file, String ext) {
        if (Arrays.asList("shp", "shx", "dbf", "prj").contains(ext)) {
            throw new GisBizException(GisErrorCode.SPATIAL_PARSE_FAILED,
                    "SHP 数据请打包为 ZIP 上传（需包含 .shp/.shx/.dbf/.prj 四件套）");
        }
    }

    /**
     * 计算文件 MD5。
     *
     * @param file 文件
     * @return 十六进制 MD5
     * @throws IOException 读取失败
     */
    String md5Of(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 算法不可用", e);
        }
    }

    /**
     * 按扩展名推断资产类型。
     *
     * @param ext 扩展名
     * @return 资产类型
     */
    String inferAssetType(String ext) {
        switch (ext) {
            case "zip":
            case "shp":
            case "shx":
            case "dbf":
            case "prj":
            case "cpg":
            case "geojson":
            case "json":
            case "gpkg":
            case "gdb":
                return "SHP";
            case "dxf":
            case "dwg":
                return "CAD";
            case "tif":
            case "tiff":
            case "img":
            case "jp2":
                return "ORTHO";
            case "ifc":
                return "IFC";
            case "osgb":
            case "b3dm":
                return "OSGB";
            case "las":
            case "laz":
                return "LAS";
            default:
                return "OTHER";
        }
    }

    /**
     * 分片临时目录。
     *
     * @param uploadId 上传 ID
     * @return 目录路径
     */
    Path chunkDir(String uploadId) {
        return Path.of(dataRoot, "chunks", uploadId);
    }

    /**
     * 清理分片临时目录。
     *
     * @param uploadId 上传 ID
     */
    void cleanupChunkDir(String uploadId) {
        Path dir = chunkDir(uploadId);
        try (var walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // 忽略
                }
            });
        } catch (IOException e) {
            log.warn("清理分片目录失败：{}", e.getMessage());
        }
    }
}
