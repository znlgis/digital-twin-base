package com.ruoyi.emg.service.impl;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.system.service.ISysUserService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 平台用户表读取（master / MySQL）。
 *
 * <p><b>为什么单独一个 Bean</b>：这里踩过一个很隐蔽的坑。业务方法标了
 * {@code @Transactional}，事务一开就把 SLAVE（PostgreSQL）连接绑到了线程上；
 * 此时在方法体内部再改「当前数据源」毫无作用——连接不会再重新获取。
 * 表现是：日志里明明是「切到 MASTER」，执行的 SQL 却仍然打到 PostgreSQL，
 * 报 {@code relation "sys_user" does not exist}。</p>
 *
 * <p>更糟的是后续行为：失败发生在 SLAVE 事务内部，PostgreSQL 会把整个事务置为
 * aborted，于是<b>同一事务后续所有语句</b>都报 {@code current transaction is aborted}，
 * 原本正常业务也跟着失败。日志里看到的是「切回 SLAVE 之后又错一次」，很容易误判成
 * 数据源切换失效。</p>
 *
 * <p>正确做法是让这次平台查询<b>独立成一个事务</b>：{@code REQUIRES_NEW} 会挂起外层
 * SLAVE 事务、重新取连接；配合类/方法上的 {@code @DataSource(MASTER)}，
 * 平台的 {@code DataSourceAspect}（{@code @Order(1)}，先于事务通知执行）在
 * 新事务开始前就把上下文设成 MASTER。查询失败也只脏自己的事务，外层照常往下走。</p>
 *
 * <p><b>为什么不改平台切面</b>：平台代码归平台维护，业务模块不得反向修改平台实现
 * （V1.3 §2.7.3、BoundaryTest 约束）。在业务侧加一层即可达成同样效果。</p>
 *
 * @author 项目实施组
 */
@Component
@DataSource(DataSourceType.MASTER)
public class EmgPlatformUserReader {

    private final ISysUserService userService;

    /**
     * 构造读取器。
     *
     * @param userService 平台用户服务
     */
    public EmgPlatformUserReader(ISysUserService userService) {
        this.userService = userService;
    }

    /**
     * 在独立事务里按 ID 读平台用户。
     *
     * <p>{@code readOnly} 让驱动走只读事务，减少锁与 WAL；
     * {@code noRollbackFor} 不需要——查询失败本来就不需要回滚外层。</p>
     *
     * @param userId 用户 ID
     * @return 平台用户；不存在返回 null
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public SysUser readUser(Long userId) {
        return userService.selectUserById(userId);
    }
}
