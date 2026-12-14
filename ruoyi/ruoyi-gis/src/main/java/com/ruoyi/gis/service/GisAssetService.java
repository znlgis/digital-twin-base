package com.ruoyi.gis.service;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisDataAsset;
import com.ruoyi.gis.domain.GisExportRecord;
import com.ruoyi.gis.mapper.GisPrintMapper;
import com.ruoyi.gis.mapper.GisUploadMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据资产与导出产物服务（API-205 ~ API-207、API-610）。
 *
 * <p>依据：详细设计 §6.6 / §6.10。</p>
 *
 * <h3>删除语义</h3>
 * <p>删除只置 {@code del_flag}，不删物理文件：同一文件可能被多个图层与任务引用
 * （上传按 MD5 去重，一个 SHP 包被导入两次就是两条图层记录共享一个资产）。
 * 物理回收由独立的清理任务按引用计数做，不在请求线程里删文件。</p>
 *
 * @author 项目实施组
 */
@Service
public class GisAssetService {

    /** 导出产物所在根目录下的子目录名 */
    private static final String EXPORT_DIR = "exports";

    private final GisUploadMapper uploadMapper;
    private final GisPrintMapper printMapper;

    @Value("${gis.data.root:/data}")
    private String dataRoot;

    public GisAssetService(GisUploadMapper uploadMapper, GisPrintMapper printMapper) {
        this.uploadMapper = uploadMapper;
        this.printMapper = printMapper;
    }

    /**
     * 分页查询资产。
     *
     * @param assetName 名称模糊（可空）
     * @param assetType 类型（可空）
     * @param pageNum   页码
     * @param pageSize  每页条数
     * @return 分页结果（rows / total / pageNum / pageSize）
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> page(String assetName, String assetType, int pageNum, int pageSize) {
        int pn = Math.max(1, pageNum);
        int ps = Math.max(1, Math.min(pageSize, 200));
        int offset = (pn - 1) * ps;
        List<GisDataAsset> rows = uploadMapper.selectAssetPage(assetName, assetType, offset, ps);
        long total = uploadMapper.countAsset(assetName, assetType);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rows", rows == null ? Collections.emptyList() : rows);
        out.put("total", total);
        out.put("pageNum", pn);
        out.put("pageSize", ps);
        return out;
    }

    /**
     * 按 ID 查询资产。
     *
     * @param assetId 资产 ID
     * @return 资产
     */
    @DataSource(DataSourceType.SLAVE)
    public GisDataAsset getById(Long assetId) {
        GisDataAsset asset = uploadMapper.selectAssetById(assetId);
        if (asset == null) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "资产不存在：" + assetId);
        }
        return asset;
    }

    /**
     * 逻辑删除资产。
     *
     * @param assetId 资产 ID
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    public int delete(Long assetId) {
        GisDataAsset asset = uploadMapper.selectAssetById(assetId);
        if (asset == null) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "资产不存在：" + assetId);
        }
        return uploadMapper.deleteAssetById(assetId);
    }

    /**
     * 查询导出记录。
     *
     * @param exportId 导出记录 ID
     * @return 导出记录
     */
    @DataSource(DataSourceType.SLAVE)
    public GisExportRecord getExport(Long exportId) {
        GisExportRecord record = printMapper.selectExportById(exportId);
        if (record == null) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "导出记录不存在：" + exportId);
        }
        return record;
    }

    /**
     * 解析导出文件的绝对路径。
     *
     * <p>防路径穿越：记录里的 storagePath 必须是相对路径，拼接后必须仍在导出根目录内。
     * 数据库里的值理论上可信，但导出记录可由外部导入，不能假设它干净。</p>
     *
     * @param record 导出记录
     * @return 文件路径
     */
    public Path resolveExportFile(GisExportRecord record) {
        String rel = record.getStoragePath();
        if (rel == null || rel.isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "导出记录缺少存储路径");
        }
        Path root = Path.of(dataRoot, EXPORT_DIR).toAbsolutePath().normalize();
        Path file = root.resolve(rel).toAbsolutePath().normalize();
        if (!file.startsWith(root)) {
            throw new GisBizException(GisErrorCode.RESOURCE_FORBIDDEN, "导出路径越界");
        }
        if (!Files.exists(file)) {
            throw new GisBizException(GisErrorCode.ASSET_REFERENCED,
                    "导出文件已过期或被清理：" + record.getFileName());
        }
        return file;
    }
}
