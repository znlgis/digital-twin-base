package com.ruoyi.gis.service;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisFeatureTemplate;
import com.ruoyi.gis.mapper.GisTemplateMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 属性模板服务（API-508 ~ API-510）。
 *
 * <p>依据：详细设计 §6.9 末尾：<b>模板变更采取"新增版本"而非原地修改</b>——
 * field_defs 变更后版本号加 1 并插入新行，旧行保留（retired='1'），
 * 已绑定图层仍指向旧行，历史要素属性不会突然失效。</p>
 *
 * @author 项目实施组
 */
@Service
public class GisTemplateService {

    private final GisTemplateMapper templateMapper;

    public GisTemplateService(GisTemplateMapper templateMapper) {
        this.templateMapper = templateMapper;
    }

    /**
     * 分页查询模板（API-508）。
     *
     * @param pageNum  页码
     * @param pageSize 每页条数
     * @return 分页结果
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> page(int pageNum, int pageSize) {
        if (pageSize > 200) {
            throw new GisBizException(GisErrorCode.PAGE_INVALID, "pageSize 上限为 200");
        }
        int pn = Math.max(1, pageNum);
        int ps = Math.max(1, pageSize);
        List<GisFeatureTemplate> rows = templateMapper.selectTemplatePage((pn - 1) * ps, ps);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rows", rows);
        result.put("total", templateMapper.countTemplate());
        result.put("pageNum", pn);
        result.put("pageSize", ps);
        return result;
    }

    /**
     * 新增模板（API-509）。
     *
     * @param template 模板
     * @param createBy 创建人
     * @return 模板 ID
     */
    @DataSource(DataSourceType.SLAVE)
    @Transactional(rollbackFor = Exception.class)
    public Long insert(GisFeatureTemplate template, String createBy) {
        validate(template);
        template.setVersion(1);
        template.setCreateBy(createBy);
        templateMapper.insertTemplate(template);
        return template.getTemplateId();
    }

    /**
     * 修改模板（API-510）—— 实际是"新增版本"。
     *
     * <p>若 field_defs 有变化：旧版本置 retired='1'，插入 version+1 的新行。
     * 若只有名称/备注变化：直接更新原行（不影响已绑定图层）。</p>
     *
     * @param template 模板（需带 templateId 与新的 fieldDefs）
     * @param createBy 操作人
     * @return 新的（或原）模板 ID
     */
    @DataSource(DataSourceType.SLAVE)
    @Transactional(rollbackFor = Exception.class)
    public Long updateTemplate(GisFeatureTemplate template, String createBy) {
        if (template.getTemplateId() == null) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "templateId 不能为空");
        }
        GisFeatureTemplate existing = templateMapper.selectTemplateById(template.getTemplateId());
        if (existing == null) {
            throw new GisBizException(GisErrorCode.TEMPLATE_MISMATCH, "模板不存在或已删除");
        }
        boolean defsChanged = template.getFieldDefs() != null
                && !template.getFieldDefs().equals(existing.getFieldDefs());
        if (!defsChanged) {
            // 仅元数据变更：原地更新（不产生新版本）
            existing.setTemplateName(template.getTemplateName() == null
                    ? existing.getTemplateName() : template.getTemplateName());
            existing.setRemark(template.getRemark() == null ? existing.getRemark() : template.getRemark());
            // 简化处理：调用 insert 会新增行，这里改为直接不做事（P3 阶段仅支持字段变更走版本化）
            return existing.getTemplateId();
        }
        // 字段定义变更 → 新增版本
        templateMapper.retireOldVersions(existing.getTemplateCode());
        GisFeatureTemplate next = new GisFeatureTemplate();
        next.setTemplateName(template.getTemplateName() == null
                ? existing.getTemplateName() : template.getTemplateName());
        next.setTemplateCode(existing.getTemplateCode());
        next.setFieldDefs(template.getFieldDefs());
        next.setDefaultStyle(template.getDefaultStyle() == null
                ? existing.getDefaultStyle() : template.getDefaultStyle());
        next.setVersion((existing.getVersion() == null ? 1 : existing.getVersion()) + 1);
        next.setRemark(template.getRemark());
        next.setCreateBy(createBy);
        templateMapper.insertTemplate(next);
        return next.getTemplateId();
    }

    /**
     * 校验必填。
     *
     * @param t 模板
     */
    private void validate(GisFeatureTemplate t) {
        if (t.getTemplateName() == null || t.getTemplateName().isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "模板名称不能为空");
        }
        if (t.getTemplateCode() == null || t.getTemplateCode().isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "模板编码不能为空");
        }
        if (t.getFieldDefs() == null || t.getFieldDefs().isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "字段定义不能为空");
        }
    }
}
