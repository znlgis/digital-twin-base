package com.ruoyi.gis.service;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisExportRecord;
import com.ruoyi.gis.domain.GisPrintTemplate;
import com.ruoyi.gis.mapper.GisPrintMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 出图与导出归档服务（P311，§5.5.3 / §5.5.4）。
 *
 * <h3>出图的两步式设计（§6.10）</h3>
 * 「出图接口分两步：前端由地图应用合成图像，后端只负责归档与下载。」
 * 因此本服务<b>不做图像合成</b>——那属于地图应用（GeoLibre）的职责。
 * 后端做三件事：
 * <ol>
 *   <li>出图模板 CRUD（page_config + layout_config）；</li>
 *   <li>接收前端已合成的图像并归档到 /data/exports/；</li>
 *   <li>写导出记录（含 expire_time，供清理任务回收）。</li>
 * </ol>
 *
 * <p>这个分工避免了在后端重复实现地图渲染，也保证出图效果与用户在屏幕上看到的一致。</p>
 *
 * @author 项目实施组
 */
@Service
public class GisPrintService {

    private static final Logger log = LoggerFactory.getLogger(GisPrintService.class);

    /** 导出文件保留天数（§4.10：导出文件默认 7 天） */
    private static final int EXPIRE_DAYS = 7;

    /** 允许的导出图像格式 */
    private static final List<String> IMAGE_FORMATS = List.of("png", "jpg", "jpeg", "pdf");

    private final GisPrintMapper printMapper;

    @Value("${gis.data.root:/data}")
    private String dataRoot;

    public GisPrintService(GisPrintMapper printMapper) {
        this.printMapper = printMapper;
    }

    /**
     * 分页查询出图模板。
     *
     * @param ownerId  当前用户
     * @param pageNum  页码
     * @param pageSize 条数
     * @return 分页结果
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> pageTemplates(Long ownerId, int pageNum, int pageSize) {
        if (pageSize > 200) {
            throw new GisBizException(GisErrorCode.PAGE_INVALID, "pageSize 上限为 200");
        }
        int pn = Math.max(1, pageNum);
        int ps = Math.max(1, pageSize);
        List<GisPrintTemplate> rows = printMapper.selectTemplatePage(ownerId, (pn - 1) * ps, ps);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("rows", rows);
        r.put("total", printMapper.countTemplate(ownerId));
        r.put("pageNum", pn);
        r.put("pageSize", ps);
        return r;
    }

    /**
     * 新增出图模板。
     *
     * @param t        模板
     * @param ownerId  所有者
     * @param createBy 创建人
     * @return 模板 ID
     */
    @DataSource(DataSourceType.SLAVE)
    @Transactional(rollbackFor = Exception.class)
    public Long insertTemplate(GisPrintTemplate t, Long ownerId, String createBy) {
        if (t.getTemplateName() == null || t.getTemplateName().isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "模板名称不能为空");
        }
        if (t.getPageConfig() == null || t.getPageConfig().isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "页面配置不能为空");
        }
        if (t.getLayoutConfig() == null || t.getLayoutConfig().isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "版式配置不能为空");
        }
        t.setOwnerId(ownerId);
        t.setCreateBy(createBy);
        printMapper.insertTemplate(t);
        return t.getTemplateId();
    }

    /**
     * 修改出图模板。
     *
     * @param t       模板
     * @param ownerId 当前用户（只能改自己的）
     * @param updateBy 操作人
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    public int updateTemplate(GisPrintTemplate t, Long ownerId, String updateBy) {
        if (t.getTemplateId() == null) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "templateId 不能为空");
        }
        t.setOwnerId(ownerId);
        t.setUpdateBy(updateBy);
        int n = printMapper.updateTemplate(t);
        if (n == 0) {
            throw new GisBizException(GisErrorCode.RESOURCE_FORBIDDEN, "模板不存在或无权修改");
        }
        return n;
    }

    /**
     * 删除出图模板。
     *
     * @param templateId 模板 ID
     * @param ownerId    当前用户
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    public int deleteTemplate(Long templateId, Long ownerId) {
        int n = printMapper.deleteTemplate(templateId, ownerId);
        if (n == 0) {
            throw new GisBizException(GisErrorCode.RESOURCE_FORBIDDEN, "模板不存在或无权删除");
        }
        return n;
    }

    /**
     * 归档前端已合成的出图文件（§6.10 第二步：后端只负责归档与下载）。
     *
     * <p>前端把 GeoLibre 合成的图像以 base64 或二进制提交，后端落盘并写导出记录。
     * 接收 base64 是因为插件运行在跨域 iframe 中，直接传二进制受 CORS 预检限制。</p>
     *
     * @param fileName    文件名
     * @param base64Data  base64 编码的图像数据
     * @param paramsJson  出图参数
     * @param createBy    创建人
     * @return 导出记录
     */
    @DataSource(DataSourceType.SLAVE)
    @Transactional(rollbackFor = Exception.class)
    public GisExportRecord archiveImage(String fileName, String base64Data,
                                        String paramsJson, String createBy) {
        if (base64Data == null || base64Data.isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "图像数据为空");
        }
        String safeName = fileName == null ? "print.png" : fileName.replaceAll("[\\/:*?\"<>|]", "_");
        String ext = "png";
        int dot = safeName.lastIndexOf('.');
        if (dot > 0) {
            ext = safeName.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
        }
        if (!IMAGE_FORMATS.contains(ext)) {
            throw new GisBizException(GisErrorCode.UNSUPPORTED_FORMAT,
                    "不支持的出图格式：" + ext + "（支持 " + String.join("/", IMAGE_FORMATS) + "）");
        }

        byte[] bytes;
        try {
            bytes = java.util.Base64.getDecoder().decode(base64Data);
        } catch (IllegalArgumentException e) {
            throw new GisBizException(GisErrorCode.FILE_INTEGRITY_FAILED,
                    "图像 base64 解码失败：" + e.getMessage());
        }
        if (bytes.length == 0) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "图像数据为 0 字节");
        }

        String datePath = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy/MM"));
        String unique = safeName.substring(0, Math.max(0, safeName.lastIndexOf('.')))
                + "_" + System.currentTimeMillis() + "." + ext;
        Path dir = Path.of(dataRoot, "exports", datePath);
        try {
            Files.createDirectories(dir);
            Path target = dir.resolve(unique);
            Files.write(target, bytes);
            String relative = "exports/" + datePath + "/" + unique;

            GisExportRecord r = new GisExportRecord();
            r.setExportType("PRINT");
            r.setFileName(safeName);
            r.setStoragePath(relative);
            r.setFileSize((long) bytes.length);
            r.setFileMd5(md5(bytes));
            r.setParamsJson(paramsJson == null ? "{}" : paramsJson);
            r.setStatus("1");
            r.setExpireTime(new java.util.Date(
                    System.currentTimeMillis() + EXPIRE_DAYS * 24L * 3600_000L));
            r.setCreateBy(createBy);
            printMapper.insertExportRecord(r);
            log.info("出图归档完成：{}（{} 字节）-> {}", safeName, bytes.length, relative);
            return r;
        } catch (java.io.IOException e) {
            throw new GisBizException(GisErrorCode.TASK_EXECUTE_FAILED,
                    "出图文件写入失败：" + e.getMessage(), e);
        }
    }

    /**
     * 分页查询导出记录。
     *
     * @param createBy 创建人
     * @param pageNum  页码
     * @param pageSize 条数
     * @return 分页结果
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> pageExports(String createBy, int pageNum, int pageSize) {
        if (pageSize > 200) {
            throw new GisBizException(GisErrorCode.PAGE_INVALID, "pageSize 上限为 200");
        }
        int pn = Math.max(1, pageNum);
        int ps = Math.max(1, pageSize);
        List<GisExportRecord> rows = printMapper.selectExportPage(createBy, (pn - 1) * ps, ps);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("rows", rows);
        r.put("pageNum", pn);
        r.put("pageSize", ps);
        return r;
    }

    /**
     * 按 ID 查询导出记录（下载前校验）。
     *
     * @param exportId 记录 ID
     * @param createBy 当前用户（只能取自己的）
     * @return 记录
     */
    @DataSource(DataSourceType.SLAVE)
    public GisExportRecord getExport(Long exportId, String createBy) {
        GisExportRecord r = printMapper.selectExportById(exportId);
        if (r == null) {
            throw new GisBizException(GisErrorCode.RESOURCE_FORBIDDEN, "导出记录不存在");
        }
        if (!java.util.Objects.equals(r.getCreateBy(), createBy)) {
            throw new GisBizException(GisErrorCode.RESOURCE_FORBIDDEN, "无权访问该导出文件");
        }
        return r;
    }

    /**
     * 计算 MD5。
     *
     * @param bytes 字节
     * @return 十六进制 MD5
     */
    private String md5(byte[] bytes) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("MD5").digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            return null;
        }
    }
}
