package com.ruoyi.emg.library;

import com.ruoyi.emg.domain.dto.EmgIconImportDto;
import com.ruoyi.emg.domain.dto.EmgIconUpsertDto;
import com.ruoyi.emg.domain.vo.EmgIconCatalogNodeVo;
import com.ruoyi.emg.domain.vo.EmgIconDeleteVo;
import com.ruoyi.emg.domain.vo.EmgIconFileVo;
import com.ruoyi.emg.domain.vo.EmgIconImportResultVo;
import com.ruoyi.emg.domain.vo.EmgIconPageVo;
import com.ruoyi.emg.domain.vo.EmgIconVo;

import java.util.List;

/**
 * 图标库服务（API-E501—E508）。
 *
 * <p>依据：详设 §6.7 表 6-12、业务方案 §5.8 表 5-12。接口与实现分离，便于单测直接构造。</p>
 *
 * @author 项目实施组
 */
public interface EmgIconService {

    /**
     * 图标分类树（E501）。
     *
     * @param viewerId 查看者用户 ID（个人分类仅属主可见）
     * @return 一级分类列表，含 children
     */
    List<EmgIconCatalogNodeVo> catalogTree(Long viewerId);

    /**
     * 图标分页（E502）。
     *
     * @param categoryId 分类筛选，可空
     * @param keyword    关键词，可空
     * @param status     状态筛选，可空
     * @param pageNum    页码
     * @param pageSize   每页条数
     * @param viewerId   查看者
     * @return 分页结果
     */
    EmgIconPageVo page(Long categoryId, String keyword, String status, Integer pageNum, Integer pageSize,
                       Long viewerId);

    /**
     * 上传图标（E503）。
     *
     * @param iconName    名称
     * @param iconCode    编码
     * @param categoryId  分类 ID
     * @param keywords    关键词，可空
     * @param content     文件内容（SVG 文本或 PNG 字节）
     * @param contentType 声明的 MIME
     * @param userId      上传者
     * @return 图标视图
     */
    EmgIconVo upload(String iconName, String iconCode, Long categoryId, String keywords, byte[] content,
                     String contentType, Long userId);

    /**
     * 更新图标元数据（E504）。
     *
     * @param iconId 图标 ID
     * @param dto    入参
     * @param userId 操作人
     * @return 图标视图
     */
    EmgIconVo update(Long iconId, EmgIconUpsertDto dto, Long userId);

    /**
     * 删除图标（E505）。
     *
     * @param iconId 图标 ID
     * @param userId 操作人
     * @return 删除结果
     */
    EmgIconDeleteVo delete(Long iconId, Long userId);

    /**
     * 关键词检索（E506）。
     *
     * @param keyword    关键词，必填
     * @param categoryId 分类筛选，可空
     * @param pageNum    页码
     * @param pageSize   每页条数
     * @param viewerId   查看者
     * @return 分页结果
     */
    EmgIconPageVo search(String keyword, Long categoryId, Integer pageNum, Integer pageSize, Long viewerId);

    /**
     * 批量导入（E507）。
     *
     * @param dto    清单
     * @param userId 操作人
     * @return 导入结果（部分成功）
     */
    EmgIconImportResultVo importIcons(EmgIconImportDto dto, Long userId);

    /**
     * 图标文件流（E508）。
     *
     * @param iconId 图标 ID
     * @return 文件内容与元数据
     */
    EmgIconFileVo file(Long iconId);
}
