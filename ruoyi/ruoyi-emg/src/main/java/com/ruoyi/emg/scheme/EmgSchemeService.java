package com.ruoyi.emg.scheme;

import com.ruoyi.emg.domain.dto.EmgSchemeArchiveDto;
import com.ruoyi.emg.domain.dto.EmgSchemeMaterializeDto;
import com.ruoyi.emg.domain.dto.EmgSchemeQueryDto;
import com.ruoyi.emg.domain.dto.EmgSchemeRestoreDto;
import com.ruoyi.emg.domain.dto.EmgSchemeShareDto;
import com.ruoyi.emg.domain.vo.EmgSchemeArchiveVo;
import com.ruoyi.emg.domain.vo.EmgSchemeDeleteVo;
import com.ruoyi.emg.domain.vo.EmgSchemeExportVo;
import com.ruoyi.emg.domain.vo.EmgSchemeMaterializeVo;
import com.ruoyi.emg.domain.vo.EmgSchemePageVo;
import com.ruoyi.emg.domain.vo.EmgSchemePublishVo;
import com.ruoyi.emg.domain.vo.EmgSchemeReplayVo;
import com.ruoyi.emg.domain.vo.EmgSchemeShareResultVo;
import com.ruoyi.emg.domain.vo.EmgSchemeShareVo;
import com.ruoyi.emg.domain.vo.EmgSchemeVersionDetailVo;
import com.ruoyi.emg.domain.vo.EmgSchemeVersionVo;

import java.util.List;

/**
 * 方案服务（API-E701—E712）。
 *
 * <p>依据：详设 §6.8 表 6-14/6-15/6-16、业务方案 §5.6 表 5-8/5-9/5-10。
 * 接口与实现分离，便于控制器与单测各自只依赖契约。</p>
 *
 * @author 项目实施组
 */
public interface EmgSchemeService {

    /**
     * 归档生成版本（E701）。
     *
     * @param dto          入参
     * @param userId       操作人
     * @param deptId       操作人部门（快照可见性）
     * @param operatorName 操作人姓名
     * @return 归档结果
     */
    EmgSchemeArchiveVo archive(EmgSchemeArchiveDto dto, Long userId, Long deptId, String operatorName);

    /**
     * 版本列表（E702）。
     *
     * @param schemeId 方案 ID
     * @param userId   查看者
     * @param deptId   查看者部门
     * @return 版本列表（倒序）
     */
    List<EmgSchemeVersionVo> versions(Long schemeId, Long userId, Long deptId);

    /**
     * 版本详情（E703）。
     *
     * @param schemeId  方案 ID
     * @param versionNo 版本号
     * @param userId    查看者
     * @param deptId    查看者部门
     * @return 版本详情（含快照内容）
     */
    EmgSchemeVersionDetailVo versionDetail(Long schemeId, Integer versionNo, Long userId, Long deptId);

    /**
     * 恢复为新版本（E704）。
     *
     * @param schemeId     方案 ID
     * @param versionNo    源版本号
     * @param dto          入参（变更说明）
     * @param userId       操作人
     * @param operatorName 操作人姓名
     * @return 新版本信息
     */
    EmgSchemeArchiveVo restore(Long schemeId, Integer versionNo, EmgSchemeRestoreDto dto, Long userId,
                               String operatorName);

    /**
     * 发布方案（E705）。
     *
     * @param schemeId 方案 ID
     * @param userId   操作人
     * @return 发布结果
     */
    EmgSchemePublishVo publish(Long schemeId, Long userId);

    /**
     * 共享方案（E706）。
     *
     * @param schemeId 方案 ID
     * @param dto      入参
     * @param userId   操作人
     * @return 共享结果
     */
    EmgSchemeShareResultVo share(Long schemeId, EmgSchemeShareDto dto, Long userId);

    /**
     * 撤销共享（E707）。
     *
     * @param shareId 共享 ID
     * @param userId  操作人
     * @return 撤销后的共享记录
     */
    EmgSchemeShareVo revoke(Long shareId, Long userId);

    /**
     * 方案检索（E708）。
     *
     * @param query  检索条件
     * @param userId 查看者
     * @param deptId 查看者部门
     * @return 分页结果
     */
    EmgSchemePageVo page(EmgSchemeQueryDto query, Long userId, Long deptId);

    /**
     * 删除方案（E709）。
     *
     * @param schemeId 方案 ID
     * @param userId   操作人
     * @return 删除结果
     */
    EmgSchemeDeleteVo delete(Long schemeId, Long userId);

    /**
     * 导出方案包（E710）。
     *
     * @param schemeId 方案 ID
     * @param userId   操作人
     * @return 异步任务号
     */
    EmgSchemeExportVo export(Long schemeId, Long userId);

    /**
     * 物化为平台图层（E711）。
     *
     * @param schemeId 方案 ID
     * @param dto      入参
     * @param userId   操作人
     * @return 物化结果
     */
    EmgSchemeMaterializeVo materialize(Long schemeId, EmgSchemeMaterializeDto dto, Long userId);

    /**
     * 方案重放数据（E712）。
     *
     * @param schemeId 方案 ID
     * @param afterSeq 起始序号
     * @param pageSize 单页条数（≤500）
     * @param userId   查看者
     * @param deptId   查看者部门
     * @return 重放数据（首帧为版本快照）
     */
    EmgSchemeReplayVo replay(Long schemeId, Long afterSeq, Integer pageSize, Long userId, Long deptId);
}
