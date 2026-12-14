package com.ruoyi.emg.mapper;

import com.ruoyi.emg.domain.entity.EmgRoomTemplate;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 事件模板 Mapper（emg.emg_room_template）。
 *
 * <p>依据：详设 §6.7 表 6-13（E601—E604、E609/E610）与业务方案 §5.7。
 * 默认模板的唯一性由部分唯一索引在库层保证，这里提供
 * {@link #clearDefault} 在设新默认前释放原默认，两步在同一事务内完成。</p>
 *
 * @author 项目实施组
 */
public interface EmgRoomTemplateMapper {

    /**
     * 插入事件模板。
     *
     * @param template 模板实体
     * @return 影响行数
     */
    int insert(EmgRoomTemplate template);

    /**
     * 更新事件模板（名称、事件类型、图标分类、图层结构、配色、默认标识、状态）。
     *
     * @param template 模板实体，必须带 templateId
     * @return 影响行数
     */
    int updateSelective(EmgRoomTemplate template);

    /**
     * 按主键查询模板。
     *
     * @param templateId 模板 ID
     * @return 模板；不存在返回 null
     */
    EmgRoomTemplate selectById(@Param("templateId") Long templateId);

    /**
     * 查询指定事件类型的默认启用模板（建房时读取一次）。
     *
     * @param eventType 事件类型
     * @return 模板；无默认返回 null
     */
    EmgRoomTemplate selectDefaultByEventType(@Param("eventType") String eventType);

    /**
     * 分页查询可见事件模板。
     *
     * @param eventType 事件类型筛选，可空
     * @param keyword   名称关键字，可空
     * @param viewerId  查看者用户 ID
     * @param offset    偏移量
     * @param limit     每页条数
     * @return 模板列表，默认模板优先
     */
    List<EmgRoomTemplate> selectPage(@Param("eventType") String eventType, @Param("keyword") String keyword,
                                     @Param("viewerId") Long viewerId, @Param("offset") int offset,
                                     @Param("limit") int limit);

    /**
     * 统计总数，条件与 {@link #selectPage} 一致。
     *
     * @param eventType 事件类型
     * @param keyword   关键字
     * @param viewerId  查看者
     * @return 总数
     */
    long countPage(@Param("eventType") String eventType, @Param("keyword") String keyword,
                   @Param("viewerId") Long viewerId);

    /**
     * 清除指定事件类型的默认标识（设新默认前调用）。
     *
     * @param eventType 事件类型
     * @param excludeId 要保留的模板 ID，可空
     * @return 影响行数
     */
    int clearDefault(@Param("eventType") String eventType, @Param("excludeId") Long excludeId);

    /**
     * 统计被房间引用的次数（删除保护）。
     *
     * @param templateId 模板 ID
     * @return 引用数
     */
    long countReferencedByRoom(@Param("templateId") Long templateId);

    /**
     * 更新状态。
     *
     * @param templateId 模板 ID
     * @param status     ON/OFF
     * @return 影响行数
     */
    int updateStatus(@Param("templateId") Long templateId, @Param("status") String status);

    /**
     * 物理删除模板（仅未被引用且非系统预置时调用）。
     *
     * @param templateId 模板 ID
     * @return 影响行数
     */
    int deleteById(@Param("templateId") Long templateId);
}
