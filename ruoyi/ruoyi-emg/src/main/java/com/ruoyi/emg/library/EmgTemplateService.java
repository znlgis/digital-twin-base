package com.ruoyi.emg.library;

import com.ruoyi.emg.domain.dto.EmgCardTemplateUpsertDto;
import com.ruoyi.emg.domain.dto.EmgRoomTemplateUpsertDto;
import com.ruoyi.emg.domain.dto.EmgTemplateApplyDto;
import com.ruoyi.emg.domain.dto.EmgTextTemplateUpsertDto;
import com.ruoyi.emg.domain.vo.EmgCardTemplatePageVo;
import com.ruoyi.emg.domain.vo.EmgCardTemplateVo;
import com.ruoyi.emg.domain.vo.EmgRoomTemplatePageVo;
import com.ruoyi.emg.domain.vo.EmgRoomTemplateVo;
import com.ruoyi.emg.domain.vo.EmgTemplateApplyVo;
import com.ruoyi.emg.domain.vo.EmgTemplatePreviewVo;
import com.ruoyi.emg.domain.vo.EmgTextTemplatePageVo;
import com.ruoyi.emg.domain.vo.EmgTextTemplateVo;

/**
 * 模板服务（API-E601—E610）。
 *
 * <p>依据：详设 §6.7 表 6-13、业务方案 §5.7 表 5-11、§5.10 表 5-16/5-17。
 * 三套模板（事件/文本/卡片）共用一个服务：它们的「删除保护 + 作用域」规则完全相同，
 * 拆成三个服务会让这三条规则各写一遍。</p>
 *
 * @author 项目实施组
 */
public interface EmgTemplateService {

    /**
     * 事件模板分页（E601）。
     *
     * @param eventType 事件类型，可空
     * @param keyword   名称关键字，可空
     * @param pageNum   页码
     * @param pageSize  每页条数
     * @param viewerId  查看者
     * @return 分页结果
     */
    EmgRoomTemplatePageVo pageRoomTemplate(String eventType, String keyword, Integer pageNum,
                                           Integer pageSize, Long viewerId);

    /**
     * 新建事件模板（E602）。
     *
     * @param dto    入参
     * @param userId 操作人
     * @return 模板视图
     */
    EmgRoomTemplateVo createRoomTemplate(EmgRoomTemplateUpsertDto dto, Long userId);

    /**
     * 更新事件模板（E603）。
     *
     * @param templateId 模板 ID
     * @param dto        入参
     * @param userId     操作人
     * @return 模板视图
     */
    EmgRoomTemplateVo updateRoomTemplate(Long templateId, EmgRoomTemplateUpsertDto dto, Long userId);

    /**
     * 删除事件模板（E604）。
     *
     * @param templateId 模板 ID
     * @param userId     操作人
     * @return 被删除的模板 ID
     */
    Long deleteRoomTemplate(Long templateId, Long userId);

    /**
     * 文本模板分页（E605）。
     *
     * @param textType 类型，可空
     * @param keyword  关键字，可空
     * @param pageNum  页码
     * @param pageSize 每页条数
     * @param viewerId 查看者
     * @return 分页结果
     */
    EmgTextTemplatePageVo pageTextTemplate(String textType, String keyword, Integer pageNum,
                                           Integer pageSize, Long viewerId);

    /**
     * 新增或更新文本模板（E606）。
     *
     * @param dto    入参（textTplId 为空表示新增）
     * @param userId 操作人
     * @return 模板视图
     */
    EmgTextTemplateVo saveTextTemplate(EmgTextTemplateUpsertDto dto, Long userId);

    /**
     * 卡片模板分页（E607）。
     *
     * @param eventType 事件类型，可空
     * @param keyword   关键字，可空
     * @param pageNum   页码
     * @param pageSize  每页条数
     * @param viewerId  查看者
     * @return 分页结果
     */
    EmgCardTemplatePageVo pageCardTemplate(String eventType, String keyword, Integer pageNum,
                                           Integer pageSize, Long viewerId);

    /**
     * 新增或更新卡片模板（E608）。
     *
     * @param dto    入参（cardTplId 为空表示新增）
     * @param userId 操作人
     * @return 模板视图
     */
    EmgCardTemplateVo saveCardTemplate(EmgCardTemplateUpsertDto dto, Long userId);

    /**
     * 模板应用到房间（E609）。
     *
     * @param dto          入参
     * @param userId       操作人
     * @param operatorName 操作人姓名
     * @return 应用结果（含 skippedCount）
     */
    EmgTemplateApplyVo apply(EmgTemplateApplyDto dto, Long userId, String operatorName);

    /**
     * 应用预览（E610）。
     *
     * @param roomNo     房间号
     * @param templateId 模板 ID
     * @param userId     查看者
     * @return 预览结构
     */
    EmgTemplatePreviewVo preview(String roomNo, Long templateId, Long userId);
}
