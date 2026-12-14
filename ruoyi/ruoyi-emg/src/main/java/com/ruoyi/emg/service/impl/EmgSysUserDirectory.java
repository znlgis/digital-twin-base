package com.ruoyi.emg.service.impl;

import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.emg.domain.dto.EmgMemberInfo;
import com.ruoyi.emg.service.EmgMemberDirectory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 基于平台用户服务的成员目录实现。
 *
 * <p>依据：详设 V1.0 §6.4——成员接口要返回 userName 与 deptName，落成员表时按快照存。</p>
 *
 * <h3>为什么用 ObjectProvider 而不是直接注入</h3>
 * <p>业务独立部署时容器里没有平台用户服务；直接注入会导致启动失败。
 * 用 ObjectProvider 后缺失时返回 null，调用方降级为占位名，加人流程仍可完成。</p>
 *
 * <h3>为什么读用户要切到独立事务</h3>
 * <p>平台用户表在 MySQL（master），业务表在 PostgreSQL（slave）。调用方这些方法
 * 都带 {@code @Transactional}，事务开启即绑定 SLAVE 连接，方法体内改数据源无效；
 * 且在 SLAVE 事务里跑失败语句会把事务置为 aborted，拖垮后续正常业务。
 * 因此真正的读取交给 {@link EmgPlatformUserReader}——它用 REQUIRES_NEW 独立事务 +
 * MASTER 数据源。本类只负责降级与快照组装。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgSysUserDirectory implements EmgMemberDirectory {

    private static final Logger log = LoggerFactory.getLogger(EmgSysUserDirectory.class);

    private final ObjectProvider<EmgPlatformUserReader> readerProvider;

    /**
     * 构造目录实现。
     *
     * @param readerProvider 平台用户读取器，业务独立部署时可缺失
     */
    public EmgSysUserDirectory(ObjectProvider<EmgPlatformUserReader> readerProvider) {
        this.readerProvider = readerProvider;
    }

    /**
     * 查询用户信息。
     *
     * @param userId 用户 ID
     * @return 用户信息；读取器缺失、用户不存在或查询异常时返回 null
     */
    @Override
    public EmgMemberInfo lookup(Long userId) {
        if (userId == null) {
            return null;
        }
        EmgPlatformUserReader reader = readerProvider.getIfAvailable();
        if (reader == null) {
            return null;
        }
        try {
            SysUser user = reader.readUser(userId);
            if (user == null) {
                return null;
            }
            String userName = user.getNickName() == null || user.getNickName().isBlank()
                    ? user.getUserName() : user.getNickName();
            String deptName = user.getDept() == null ? null : user.getDept().getDeptName();
            return new EmgMemberInfo(userId, userName, user.getDeptId(), deptName);
        } catch (RuntimeException e) {
            // 读平台用户失败不应阻断建房/入房：成员先以占位名落库，后续可补齐。
            // 独立事务保证这次失败不会污染外层的 SLAVE 事务。
            log.warn("查询平台用户信息失败：userId={}, cause={}", userId, e.getMessage());
            return null;
        }
    }
}
