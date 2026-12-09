package com.ruoyi.gis.mapper;

import com.ruoyi.gis.domain.GisExportRecord;
import com.ruoyi.gis.domain.GisPrintTemplate;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 出图模板与导出记录 Mapper（§5.5.3 / §5.5.4）。
 *
 * @author 项目实施组
 */
public interface GisPrintMapper {

    /**
     * 分页查询出图模板（自己的 + 共享的）。
     *
     * @param ownerId 当前用户
     * @param offset  偏移
     * @param limit   条数
     * @return 模板列表
     */
    List<GisPrintTemplate> selectTemplatePage(@Param("ownerId") Long ownerId,
                                              @Param("offset") int offset,
                                              @Param("limit") int limit);

    /**
     * 统计可见模板数。
     *
     * @param ownerId 当前用户
     * @return 总数
     */
    int countTemplate(@Param("ownerId") Long ownerId);

    /**
     * 按 ID 查询模板。
     *
     * @param templateId 模板 ID
     * @return 模板
     */
    GisPrintTemplate selectTemplateById(@Param("templateId") Long templateId);

    /**
     * 新增模板。
     *
     * @param t 模板
     * @return 影响行数
     */
    int insertTemplate(GisPrintTemplate t);

    /**
     * 修改模板。
     *
     * @param t 模板
     * @return 影响行数
     */
    int updateTemplate(GisPrintTemplate t);

    /**
     * 逻辑删除模板。
     *
     * @param templateId 模板 ID
     * @param ownerId    所有者
     * @return 影响行数
     */
    int deleteTemplate(@Param("templateId") Long templateId, @Param("ownerId") Long ownerId);

    /**
     * 新增导出记录。
     *
     * @param r 记录
     * @return 影响行数
     */
    int insertExportRecord(GisExportRecord r);

    /**
     * 分页查询导出记录。
     *
     * @param createBy 创建人
     * @param offset   偏移
     * @param limit    条数
     * @return 记录列表
     */
    List<GisExportRecord> selectExportPage(@Param("createBy") String createBy,
                                           @Param("offset") int offset,
                                           @Param("limit") int limit);

    /**
     * 按 exportId 查询导出记录。
     *
     * @param exportId 记录 ID
     * @return 记录
     */
    GisExportRecord selectExportById(@Param("exportId") Long exportId);
}
