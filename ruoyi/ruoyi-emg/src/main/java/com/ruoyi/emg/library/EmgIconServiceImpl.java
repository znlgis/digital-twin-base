package com.ruoyi.emg.library;

import com.ruoyi.emg.collab.EmgDataSourceContext;
import com.ruoyi.emg.domain.dto.EmgIconImportDto;
import com.ruoyi.emg.domain.dto.EmgIconUpsertDto;
import com.ruoyi.emg.domain.entity.EmgIcon;
import com.ruoyi.emg.domain.entity.EmgIconCatalog;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgIconCatalogNodeVo;
import com.ruoyi.emg.domain.vo.EmgIconDeleteVo;
import com.ruoyi.emg.domain.vo.EmgIconFileVo;
import com.ruoyi.emg.domain.vo.EmgIconImportResultVo;
import com.ruoyi.emg.domain.vo.EmgIconImportResultVo.EmgIconImportFailureVo;
import com.ruoyi.emg.domain.vo.EmgIconPageVo;
import com.ruoyi.emg.domain.vo.EmgIconVo;
import com.ruoyi.emg.mapper.EmgIconCatalogMapper;
import com.ruoyi.emg.mapper.EmgIconMapper;
import com.ruoyi.emg.service.spi.EmgAssetSpiAdapter;
import com.ruoyi.gis.spi.dto.AssetUploadCmd;
import com.ruoyi.gis.spi.dto.AssetVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 图标库实现（E501—E508）。
 *
 * <p>依据：详设 §6.7 表 6-12、业务方案 §5.8 表 5-12/5-13。</p>
 *
 * <h3>为什么位图必须走 SPI-05</h3>
 * <p>表 6-12 明确「位图经 SPI-05 调用平台存储能力，返回 asset_id；文件读取接口按 asset_id 取流，
 * 不在数据库存二进制」。数据库只存 asset_id 有两个直接收益：图标库不随图片增长，
 * 备份与迁移不需要搬运二进制；对象存储可以独立做 CDN 与签名地址。
 * 上传失败时返回 6032 且<b>不写库</b>——写一条没有 asset_id 的位图记录，
 * 会在列表里留下一个永远打不开的破图。</p>
 *
 * <h3>个人图标的可见范围为什么取「仅属主」</h3>
 * <p>业务方案表 5-12 写「个性图标仅上传者与其部门可见」，但 emg_icon 表没有 dept_id 列
 * （代码 5-4 也没有）。在业务侧再查一次平台用户目录可以得到 dept，但那会让一次
 * 图标列表查询变成 N 次平台调用，且独立部署时目录可能不可用。
 * 因此本实现取更严格的「仅属主可见」：宁可让同部门同事看不到，
 * 也不能因为查不到部门而把个人图标泄漏给全房间。</p>
 *
 * <h3>删除为什么是逻辑删除</h3>
 * <p>被图形引用的图标不可删除（6022）。未被引用的图标走 {@code deleted=true} 而不是物理删除：
 * 图标编码全局唯一，物理删除后同一个编码可以被重新分配，而历史留痕里的 icon_id
 * 会指向一个「曾经存在但已消失」的编号，追溯时无法判断是数据被删还是编号复用。</p>
 *
 * @author 项目实施组
 */
@Service
public class EmgIconServiceImpl implements EmgIconService {

    private static final Logger log = LoggerFactory.getLogger(EmgIconServiceImpl.class);

    /** 分页硬上限（§6.1） */
    private static final int MAX_PAGE_SIZE = 200;

    /** 批量导入单次上限（与 §6.1 批量约定一致） */
    private static final int MAX_IMPORT_ITEMS = 100;

    /** 图标名称与编码长度上限 */
    private static final int MAX_NAME_LENGTH = 64;
    private static final int MAX_CODE_LENGTH = 64;

    /** 默认显示尺寸（代码 5-4 的默认值） */
    private static final int DEFAULT_SIZE = 32;

    private final EmgIconMapper iconMapper;
    private final EmgIconCatalogMapper catalogMapper;
    private final EmgIconContentGuard contentGuard;
    private final EmgAssetSpiAdapter assetSpiAdapter;

    /**
     * 构造图标服务。
     *
     * @param iconMapper      图标 Mapper
     * @param catalogMapper   分类 Mapper
     * @param contentGuard    内容安全校验
     * @param assetSpiAdapter SPI-05 资产适配器
     */
    public EmgIconServiceImpl(EmgIconMapper iconMapper, EmgIconCatalogMapper catalogMapper,
                              EmgIconContentGuard contentGuard, EmgAssetSpiAdapter assetSpiAdapter) {
        this.iconMapper = iconMapper;
        this.catalogMapper = catalogMapper;
        this.contentGuard = contentGuard;
        this.assetSpiAdapter = assetSpiAdapter;
    }

    /**
     * 图标分类树（E501）。
     *
     * @param viewerId 查看者
     * @return 一级分类列表
     */
    @Override
    public List<EmgIconCatalogNodeVo> catalogTree(Long viewerId) {
        List<EmgIconCatalog> all = EmgDataSourceContext.runOnSlave(catalogMapper::selectEnabled);
        Map<Long, List<EmgIconCatalog>> childrenByParent = new LinkedHashMap<>();
        List<EmgIconCatalog> roots = new ArrayList<>();
        for (EmgIconCatalog catalog : all) {
            if (!visibleTo(catalog, viewerId)) {
                continue;
            }
            if (catalog.getParentId() == null) {
                roots.add(catalog);
            } else {
                childrenByParent.computeIfAbsent(catalog.getParentId(), k -> new ArrayList<>()).add(catalog);
            }
        }
        Comparator<EmgIconCatalog> order = Comparator
                .comparing(EmgIconCatalog::getSortNo, Comparator.nullsLast(Integer::compareTo))
                .thenComparing(EmgIconCatalog::getCategoryId);
        roots.sort(order);
        List<EmgIconCatalogNodeVo> nodes = new ArrayList<>(roots.size());
        for (EmgIconCatalog root : roots) {
            nodes.add(toNode(root, childrenByParent, order, 0));
        }
        return List.copyOf(nodes);
    }

    /**
     * 图标分页（E502）。
     *
     * @param categoryId 分类筛选
     * @param keyword    关键词
     * @param status     状态
     * @param pageNum    页码
     * @param pageSize   每页条数
     * @param viewerId   查看者
     * @return 分页结果
     */
    @Override
    public EmgIconPageVo page(Long categoryId, String keyword, String status, Integer pageNum,
                              Integer pageSize, Long viewerId) {
        return doPage(categoryId, blankToNull(keyword), status, pageNum, pageSize, viewerId);
    }

    /**
     * 关键词检索（E506）。
     *
     * @param keyword    关键词
     * @param categoryId 分类
     * @param pageNum    页码
     * @param pageSize   每页条数
     * @param viewerId   查看者
     * @return 分页结果
     */
    @Override
    public EmgIconPageVo search(String keyword, Long categoryId, Integer pageNum, Integer pageSize,
                                Long viewerId) {
        String normalized = blankToNull(keyword);
        if (normalized == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "检索关键词不能为空");
        }
        return doPage(categoryId, normalized, null, pageNum, pageSize, viewerId);
    }

    /**
     * 上传图标（E503）。
     *
     * @param iconName    名称
     * @param iconCode    编码
     * @param categoryId  分类
     * @param keywords    关键词
     * @param content     内容
     * @param contentType 声明的 MIME
     * @param userId      上传者
     * @return 图标视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgIconVo upload(String iconName, String iconCode, Long categoryId, String keywords,
                            byte[] content, String contentType, Long userId) {
        String name = requireText(iconName, "图标名称", MAX_NAME_LENGTH);
        String code = requireText(iconCode, "图标编码", MAX_CODE_LENGTH);
        EmgIconCatalog catalog = requireCatalog(categoryId);
        ensureCodeAvailable(code, null);
        ensureNameAvailable(catalog.getCategoryId(), name, null);
        if (content == null || content.length == 0) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "图标文件不能为空");
        }
        String declared = blankToNull(contentType);
        EmgIcon icon = new EmgIcon();
        icon.setCategoryId(catalog.getCategoryId());
        icon.setIconName(name);
        icon.setIconCode(code);
        icon.setKeywords(blankToNull(keywords));
        icon.setScope("SYSTEM");
        icon.setStatus("ON");
        icon.setOwnerId(userId);
        if (declared != null) {
            String normalized = contentGuard.normalizeContentType(declared);
            if ("image/svg+xml".equals(normalized) || contentGuard.looksLikeSvg(content)) {
                icon.setSvgText(contentGuard.validateSvg(content));
                icon.setMimeType("image/svg+xml");
                icon.setWidth(DEFAULT_SIZE);
                icon.setHeight(DEFAULT_SIZE);
            } else {
                int[] size = contentGuard.validatePng(content);
                icon.setWidth(size[0]);
                icon.setHeight(size[1]);
                icon.setMimeType("image/png");
                icon.setAssetId(uploadAsset(name, "image/png", content));
            }
        } else if (contentGuard.looksLikeSvg(content)) {
            icon.setSvgText(contentGuard.validateSvg(content));
            icon.setMimeType("image/svg+xml");
            icon.setWidth(DEFAULT_SIZE);
            icon.setHeight(DEFAULT_SIZE);
        } else if (contentGuard.looksLikePng(content)) {
            int[] size = contentGuard.validatePng(content);
            icon.setWidth(size[0]);
            icon.setHeight(size[1]);
            icon.setMimeType("image/png");
            icon.setAssetId(uploadAsset(name, "image/png", content));
        } else {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "仅支持 SVG 与 PNG");
        }
        EmgDataSourceContext.runOnSlave(() -> iconMapper.insert(icon));
        log.info("图标已上传：iconId={}, code={}, mime={}, userId={}", icon.getIconId(), code,
                icon.getMimeType(), userId);
        return toVo(EmgDataSourceContext.runOnSlave(() -> iconMapper.selectById(icon.getIconId())),
                catalog.getCategoryCode(), catalog.getCategoryName());
    }

    /**
     * 更新图标元数据（E504）。
     *
     * @param iconId 图标 ID
     * @param dto    入参
     * @param userId 操作人
     * @return 图标视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgIconVo update(Long iconId, EmgIconUpsertDto dto, Long userId) {
        EmgIcon current = requireIcon(iconId);
        requireOwnerOrSystem(current, userId);
        if (dto == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "入参不能为空");
        }
        EmgIcon update = new EmgIcon();
        update.setIconId(iconId);
        if (dto.iconName() != null) {
            String name = requireText(dto.iconName(), "图标名称", MAX_NAME_LENGTH);
            Long categoryId = dto.categoryId() == null ? current.getCategoryId() : dto.categoryId();
            ensureNameAvailable(categoryId, name, iconId);
            update.setIconName(name);
        }
        if (dto.iconCode() != null) {
            String code = requireText(dto.iconCode(), "图标编码", MAX_CODE_LENGTH);
            ensureCodeAvailable(code, iconId);
            update.setIconCode(code);
        }
        if (dto.categoryId() != null) {
            EmgIconCatalog catalog = requireCatalog(dto.categoryId());
            update.setCategoryId(catalog.getCategoryId());
        }
        if (dto.keywords() != null) {
            update.setKeywords(blankToNull(dto.keywords()));
        }
        if (dto.width() != null) {
            if (dto.width() <= 0 || dto.width() > 4096) {
                throw new EmgBizException(EmgErrorCode.TRANSPORT_FIELD_OUT_OF_RANGE, "宽度应在 1—4096 之间");
            }
            update.setWidth(dto.width());
        }
        if (dto.height() != null) {
            if (dto.height() <= 0 || dto.height() > 4096) {
                throw new EmgBizException(EmgErrorCode.TRANSPORT_FIELD_OUT_OF_RANGE, "高度应在 1—4096 之间");
            }
            update.setHeight(dto.height());
        }
        if (dto.status() != null) {
            update.setStatus(normalizeStatus(dto.status()));
        }
        EmgDataSourceContext.runOnSlave(() -> iconMapper.updateSelective(update));
        EmgIcon latest = EmgDataSourceContext.runOnSlave(() -> iconMapper.selectById(iconId));
        EmgIconCatalog catalog = EmgDataSourceContext.runOnSlave(
                () -> catalogMapper.selectById(latest.getCategoryId()));
        return toVo(latest, catalog == null ? null : catalog.getCategoryCode(),
                catalog == null ? null : catalog.getCategoryName());
    }

    /**
     * 删除图标（E505）。
     *
     * @param iconId 图标 ID
     * @param userId 操作人
     * @return 删除结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgIconDeleteVo delete(Long iconId, Long userId) {
        EmgIcon icon = requireIcon(iconId);
        requireOwnerOrSystem(icon, userId);
        long referenced = EmgDataSourceContext.runOnSlave(() -> iconMapper.countReferencedByPlot(iconId));
        if (referenced > 0) {
            throw new EmgBizException(EmgErrorCode.ICON_REFERENCED,
                    "图标被 " + referenced + " 个图形引用，只能停用（status=OFF）");
        }
        EmgDataSourceContext.runOnSlave(() -> iconMapper.markDeleted(iconId));
        log.info("图标已删除：iconId={}, userId={}", iconId, userId);
        return new EmgIconDeleteVo(iconId, true, "OFF");
    }

    /**
     * 批量导入（E507）。
     *
     * @param dto    清单
     * @param userId 操作人
     * @return 导入结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmgIconImportResultVo importIcons(EmgIconImportDto dto, Long userId) {
        if (dto == null || dto.items() == null || dto.items().isEmpty()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "导入清单不能为空");
        }
        if (dto.items().size() > MAX_IMPORT_ITEMS) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_BATCH_TOO_LARGE,
                    "单次导入不得超过 " + MAX_IMPORT_ITEMS + " 条");
        }
        int success = 0;
        List<EmgIconImportFailureVo> failures = new ArrayList<>();
        Map<String, EmgIconCatalog> catalogCache = new HashMap<>();
        for (int i = 0; i < dto.items().size(); i++) {
            EmgIconImportDto.EmgIconImportItem item = dto.items().get(i);
            try {
                EmgIconCatalog catalog = catalogCache.computeIfAbsent(item.categoryCode(), code -> {
                    EmgIconCatalog found = EmgDataSourceContext.runOnSlave(
                            () -> catalogMapper.selectByCode(code));
                    if (found == null) {
                        throw new EmgBizException(EmgErrorCode.ICON_NOT_FOUND, "分类不存在：" + code);
                    }
                    return found;
                });
                byte[] content = decodeItem(item);
                String contentType = item.svgText() != null && !item.svgText().isBlank()
                        ? "image/svg+xml" : "image/png";
                uploadInternal(item.iconName(), item.iconCode(), catalog.getCategoryId(), item.keywords(),
                        content, contentType, userId);
                success++;
            } catch (EmgBizException e) {
                failures.add(new EmgIconImportFailureVo(i, item.iconCode(), e.resolveMessage()));
            } catch (RuntimeException e) {
                failures.add(new EmgIconImportFailureVo(i, item.iconCode(),
                        e.getMessage() == null ? "导入失败" : e.getMessage()));
            }
        }
        log.info("图标批量导入完成：成功 {}，失败 {}", success, failures.size());
        return new EmgIconImportResultVo(success, failures.size(), List.copyOf(failures));
    }

    /**
     * 图标文件流（E508）。
     *
     * @param iconId 图标 ID
     * @return 文件内容
     */
    @Override
    public EmgIconFileVo file(Long iconId) {
        EmgIcon icon = requireIcon(iconId);
        if (icon.getSvgText() != null && !icon.getSvgText().isBlank()) {
            byte[] bytes = icon.getSvgText().getBytes(StandardCharsets.UTF_8);
            return new EmgIconFileVo(safeFileName(icon, "svg"), "image/svg+xml", bytes);
        }
        if (icon.getAssetId() == null || icon.getAssetId().isBlank()) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "图标没有可读取的文件");
        }
        Long assetId;
        try {
            assetId = Long.valueOf(icon.getAssetId().trim());
        } catch (NumberFormatException e) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID,
                    "图标资产标识不是平台资产 ID：" + icon.getAssetId());
        }
        byte[] bytes = assetSpiAdapter.open(assetId);
        if (bytes == null || bytes.length == 0) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "平台资产不存在或不可用");
        }
        String mime = icon.getMimeType() == null ? "image/png" : icon.getMimeType();
        return new EmgIconFileVo(safeFileName(icon, "png"), mime, bytes);
    }

    /**
     * 分页查询公共实现。
     *
     * @param categoryId 分类
     * @param keyword    关键词（已归一）
     * @param status     状态
     * @param pageNum    页码
     * @param pageSize   每页条数
     * @param viewerId   查看者
     * @return 分页结果
     */
    private EmgIconPageVo doPage(Long categoryId, String keyword, String status, Integer pageNum,
                                 Integer pageSize, Long viewerId) {
        int size = normalizePageSize(pageSize);
        int num = normalizePageNum(pageNum);
        String normalizedStatus = status == null || status.isBlank() ? null : normalizeStatus(status);
        long total = EmgDataSourceContext.runOnSlave(
                () -> iconMapper.countPage(categoryId, keyword, viewerId, normalizedStatus));
        List<EmgIcon> rows = EmgDataSourceContext.runOnSlave(() -> iconMapper.selectPage(
                categoryId, keyword, viewerId, normalizedStatus, (num - 1) * size, size));
        Map<Long, EmgIconCatalog> catalogMap = new HashMap<>();
        for (EmgIconCatalog catalog : EmgDataSourceContext.runOnSlave(catalogMapper::selectEnabled)) {
            catalogMap.put(catalog.getCategoryId(), catalog);
        }
        List<EmgIconVo> vos = new ArrayList<>(rows.size());
        for (EmgIcon row : rows) {
            EmgIconCatalog catalog = catalogMap.get(row.getCategoryId());
            vos.add(toVo(row, catalog == null ? null : catalog.getCategoryCode(),
                    catalog == null ? null : catalog.getCategoryName()));
        }
        return new EmgIconPageVo(List.copyOf(vos), total, num, size);
    }

    /**
     * 批量导入单个条目的内部上传（复用上传校验，但不重复做查重提示）。
     *
     * @param iconName    名称
     * @param iconCode    编码
     * @param categoryId  分类
     * @param keywords    关键词
     * @param content     内容
     * @param contentType MIME
     * @param userId      上传者
     */
    private void uploadInternal(String iconName, String iconCode, Long categoryId, String keywords,
                                byte[] content, String contentType, Long userId) {
        String name = requireText(iconName, "图标名称", MAX_NAME_LENGTH);
        String code = requireText(iconCode, "图标编码", MAX_CODE_LENGTH);
        ensureCodeAvailable(code, null);
        ensureNameAvailable(categoryId, name, null);
        EmgIcon icon = new EmgIcon();
        icon.setCategoryId(categoryId);
        icon.setIconName(name);
        icon.setIconCode(code);
        icon.setKeywords(blankToNull(keywords));
        icon.setScope("SYSTEM");
        icon.setStatus("ON");
        icon.setOwnerId(userId);
        if ("image/svg+xml".equals(contentType)) {
            icon.setSvgText(contentGuard.validateSvg(content));
            icon.setMimeType("image/svg+xml");
            icon.setWidth(DEFAULT_SIZE);
            icon.setHeight(DEFAULT_SIZE);
        } else {
            int[] size = contentGuard.validatePng(content);
            icon.setWidth(size[0]);
            icon.setHeight(size[1]);
            icon.setMimeType("image/png");
            icon.setAssetId(uploadAsset(name, "image/png", content));
        }
        EmgDataSourceContext.runOnSlave(() -> iconMapper.insert(icon));
    }

    /**
     * 解码导入项内容。
     *
     * @param item 导入项
     * @return 内容字节
     */
    private byte[] decodeItem(EmgIconImportDto.EmgIconImportItem item) {
        if (item.svgText() != null && !item.svgText().isBlank()) {
            return item.svgText().getBytes(StandardCharsets.UTF_8);
        }
        if (item.pngBase64() != null && !item.pngBase64().isBlank()) {
            try {
                return Base64.getDecoder().decode(item.pngBase64().trim());
            } catch (IllegalArgumentException e) {
                throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "PNG Base64 内容非法");
            }
        }
        throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "导入项缺少 svgText 或 pngBase64");
    }

    /**
     * 上传位图到平台存储。
     *
     * @param name    文件名
     * @param mime    MIME
     * @param content 内容
     * @return asset_id 字符串
     */
    private String uploadAsset(String name, String mime, byte[] content) {
        AssetVO asset = assetSpiAdapter.upload(new AssetUploadCmd(name + "." + mimeSubfix(mime), mime,
                content, "emg-icon"));
        if (asset == null || asset.getAssetId() == null) {
            // 不写库：没有 asset_id 的位图记录就是一条永远打不开的破图
            throw new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE, "图标文件上传失败，请稍后重试");
        }
        return String.valueOf(asset.getAssetId());
    }

    /**
     * 由 MIME 推导扩展名。
     *
     * @param mime MIME
     * @return 扩展名
     */
    private String mimeSubfix(String mime) {
        return "image/png".equals(mime) ? "png" : "svg";
    }

    /**
     * 安全的下载文件名。
     *
     * @param icon 图标
     * @param ext  扩展名
     * @return 文件名
     */
    private String safeFileName(EmgIcon icon, String ext) {
        String base = icon.getIconCode() == null ? "icon" + icon.getIconId() : icon.getIconCode();
        return base.replaceAll("[^A-Za-z0-9_-]", "_") + "." + ext;
    }

    /**
     * 校验分类存在且启用。
     *
     * @param categoryId 分类 ID
     * @return 分类
     */
    private EmgIconCatalog requireCatalog(Long categoryId) {
        if (categoryId == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "分类不能为空");
        }
        EmgIconCatalog catalog = EmgDataSourceContext.runOnSlave(() -> catalogMapper.selectById(categoryId));
        if (catalog == null) {
            throw new EmgBizException(EmgErrorCode.ICON_NOT_FOUND, "图标分类不存在：" + categoryId);
        }
        if (!"ON".equals(catalog.getStatus())) {
            throw new EmgBizException(EmgErrorCode.ICON_NOT_FOUND, "图标分类已停用：" + categoryId);
        }
        return catalog;
    }

    /**
     * 读取图标并要求启用状态可接受（文件流允许读停用图标：已落图仍要能显示）。
     *
     * @param iconId 图标 ID
     * @return 图标
     */
    private EmgIcon requireIcon(Long iconId) {
        if (iconId == null) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "iconId 不能为空");
        }
        EmgIcon icon = EmgDataSourceContext.runOnSlave(() -> iconMapper.selectById(iconId));
        if (icon == null) {
            throw new EmgBizException(EmgErrorCode.ICON_NOT_FOUND, "图标不存在或已删除");
        }
        return icon;
    }

    /**
     * 校验编码未被占用。
     *
     * @param code      编码
     * @param excludeId 排除的图标 ID，可空
     */
    private void ensureCodeAvailable(String code, Long excludeId) {
        EmgIcon existing = EmgDataSourceContext.runOnSlave(() -> iconMapper.selectByCode(code));
        if (existing != null && !existing.getIconId().equals(excludeId)) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_DUPLICATE, "图标编码已存在：" + code);
        }
    }

    /**
     * 校验同分类下名称未被占用。
     *
     * @param categoryId 分类
     * @param name       名称
     * @param excludeId  排除的图标 ID，可空
     */
    private void ensureNameAvailable(Long categoryId, String name, Long excludeId) {
        long same = EmgDataSourceContext.runOnSlave(() -> iconMapper.countSameName(categoryId, name, excludeId));
        if (same > 0) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_DUPLICATE, "同一分类下图标名称已存在：" + name);
        }
    }

    /**
     * 个人图标仅属主可改删。
     *
     * @param icon   图标
     * @param userId 操作人
     */
    private void requireOwnerOrSystem(EmgIcon icon, Long userId) {
        if ("PERSONAL".equals(icon.getScope()) && !java.util.Objects.equals(icon.getOwnerId(), userId)) {
            throw new EmgBizException(EmgErrorCode.PERMISSION_DENIED, "个性图标仅上传者可维护");
        }
    }

    /**
     * 分类对查看者是否可见。
     *
     * @param catalog  分类
     * @param viewerId 查看者
     * @return 可见返回 true
     */
    private boolean visibleTo(EmgIconCatalog catalog, Long viewerId) {
        return !"PERSONAL".equals(catalog.getScope())
                || java.util.Objects.equals(catalog.getOwnerId(), viewerId);
    }

    /**
     * 分类转树节点。
     *
     * @param catalog          分类
     * @param childrenByParent 子节点索引
     * @param order            排序器
     * @param depth            当前深度
     * @return 节点
     */
    private EmgIconCatalogNodeVo toNode(EmgIconCatalog catalog, Map<Long, List<EmgIconCatalog>> childrenByParent,
                                        Comparator<EmgIconCatalog> order, int depth) {
        List<EmgIconCatalog> children = childrenByParent.getOrDefault(catalog.getCategoryId(), List.of());
        List<EmgIconCatalog> sorted = new ArrayList<>(children);
        sorted.sort(order);
        List<EmgIconCatalogNodeVo> nodes = new ArrayList<>(sorted.size());
        // 层级不超过三级（表 5-12）：第四层起一律不再展开，避免构造出业务上不存在的树
        if (depth < 2) {
            for (EmgIconCatalog child : sorted) {
                nodes.add(toNode(child, childrenByParent, order, depth + 1));
            }
        }
        return new EmgIconCatalogNodeVo(catalog.getCategoryId(), catalog.getParentId(),
                catalog.getCategoryName(), catalog.getCategoryCode(), catalog.getSortNo(), catalog.getStatus(),
                List.copyOf(nodes));
    }

    /**
     * 图标实体转视图。
     *
     * @param icon         图标
     * @param categoryCode 分类编码
     * @param categoryName 分类名称
     * @return 视图
     */
    private EmgIconVo toVo(EmgIcon icon, String categoryCode, String categoryName) {
        return new EmgIconVo(icon.getIconId(), icon.getCategoryId(), categoryCode, categoryName,
                icon.getIconName(), icon.getIconCode(), icon.getAssetId(), icon.getMimeType(),
                icon.getWidth(), icon.getHeight(), icon.getKeywords(), icon.getScope(), icon.getStatus(),
                icon.getUseCount(), icon.getCreateTime());
    }

    /**
     * 校验必填文本。
     *
     * @param value 值
     * @param label 中文字段名
     * @param max   最大长度
     * @return 去空白后的值
     */
    private String requireText(String value, String label, int max) {
        if (value == null || value.isBlank()) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, label + "不能为空");
        }
        String trimmed = value.trim();
        if (trimmed.length() > max) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FIELD_OUT_OF_RANGE,
                    label + "不得超过 " + max + " 字");
        }
        return trimmed;
    }

    /**
     * 归一状态。
     *
     * @param status 入参
     * @return ON/OFF
     */
    private String normalizeStatus(String status) {
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        if (!"ON".equals(normalized) && !"OFF".equals(normalized)) {
            throw new EmgBizException(EmgErrorCode.PARAM_INVALID, "状态只能是 ON 或 OFF");
        }
        return normalized;
    }

    /**
     * 归一页码。
     *
     * @param pageNum 入参
     * @return 页码
     */
    private int normalizePageNum(Integer pageNum) {
        if (pageNum == null) {
            return 1;
        }
        if (pageNum < 1) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID, "页码必须从 1 起");
        }
        return pageNum;
    }

    /**
     * 归一每页条数。
     *
     * @param pageSize 入参
     * @return 条数
     */
    private int normalizePageSize(Integer pageSize) {
        if (pageSize == null) {
            return 20;
        }
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_PAGE_INVALID,
                    "pageSize 必须在 1—" + MAX_PAGE_SIZE + " 之间");
        }
        return pageSize;
    }

    /**
     * 空串转 null。
     *
     * @param value 入参
     * @return null 或去空白值
     */
    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
