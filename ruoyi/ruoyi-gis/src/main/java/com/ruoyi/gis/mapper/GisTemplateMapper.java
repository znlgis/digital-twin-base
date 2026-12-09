package com.ruoyi.gis.mapper;

import com.ruoyi.gis.domain.GisFeatureTemplate;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 属性模板 Mapper（API-508 ~ API-510）。
 *
 * <p>依据：详细设计 §6.9：模板变更采取<b>新增版本</b>而非原地修改，
 * 已绑定图层继续使用原版本（通过 template_id 指向旧版本行）。</p>
 *
 * @author 项目实施组
 */
public interface GisTemplateMapper {

    /**
     * 分页查询模板。
     *
     * @param offset 偏移
     * @param limit  条数
     * @return 模板列表
     */
    List<GisFeatureTemplate> selectTemplatePage(@Param("offset") int offset, @Param("limit") int limit);

    /**
     * 统计模板总数。
     *
     * @return 总数
     */
    int countTemplate();

    /**
     * 按 ID 查询。
     *
     * @param templateId 模板 ID
     * @return 模板
     */
    GisFeatureTemplate selectTemplateById(@Param("templateId") Long templateId);

    /**
     * 按编码查询最新版本。
     *
     * @param templateCode 模板编码
     * @return 模板
     */
    GisFeatureTemplate selectLatestByCode(@Param("templateCode") String templateCode);

    /**
     * 新增模板。
     *
     * @param template 模板
     * @return 影响行数
     */
    int insertTemplate(GisFeatureTemplate template);

    /**
     * 将同编码的旧版本标记为非最新（复用 gis_layer 的绑定不变，仅作版本管理）。
     *
     * @param templateCode 编码
     * @return 影响行数
     */
    int retireOldVersions(@Param("templateCode") String templateCode);
}
