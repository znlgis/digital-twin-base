package com.ruoyi.emg.collab;

import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.framework.datasource.DynamicDataSourceContextHolder;

import java.util.function.Supplier;

/**
 * 业务数据源切换辅助（可重入）。
 *
 * <p>依据：详设 V1.0 §5.1 与部署配置——业务表在 PostgreSQL 的 emg schema 上，
 * 平台系统表在 MySQL，业务访问必须显式切到 slave 数据源。</p>
 *
 * <h3>为什么不能只用 {@code @DataSource} 注解</h3>
 * 平台的 {@code DataSourceAspect} 在方法退出时无条件 {@code clearDataSourceType()}，
 * 不保存也不恢复外层值。业务里大量存在「service（slave）→ 读原语/序号/生成器（也想 slave）」
 * 的嵌套调用：内层返回时会把数据源清空，外层后续的 mapper 调用就落回默认的 master（MySQL），
 * 而 emg_room 在 MySQL 里并不存在，表现为「偶发报表不存在」这类极难定位的错误。
 *
 * <p>本辅助保存并恢复调用前的数据源：外层已是 SLAVE 时内层不会破坏它；
 * 外层为空时内层结束也会恢复为空，不会把数据源「泄漏」给同线程后续的平台查询。</p>
 *
 * <p><b>为什么不改平台切面</b>：平台代码归平台维护，业务模块不得反向修改平台实现
 * （V1.3 §2.7.3 零实现依赖、BoundaryTest 约束）。在业务侧包一层即可达成同样效果。</p>
 *
 * @author 项目实施组
 */
public final class EmgDataSourceContext {

    private EmgDataSourceContext() {
    }

    /**
     * 在 slave（PostgreSQL）数据源上执行。
     *
     * @param supplier 业务逻辑
     * @param <T>      返回类型
     * @return 执行结果
     */
    public static <T> T runOnSlave(Supplier<T> supplier) {
        String previous = DynamicDataSourceContextHolder.getDataSourceType();
        DynamicDataSourceContextHolder.setDataSourceType(DataSourceType.SLAVE.name());
        try {
            return supplier.get();
        } finally {
            if (previous == null) {
                DynamicDataSourceContextHolder.clearDataSourceType();
            } else {
                DynamicDataSourceContextHolder.setDataSourceType(previous);
            }
        }
    }

    /**
     * 在 slave（PostgreSQL）数据源上执行无返回值逻辑。
     *
     * @param runnable 业务逻辑
     */
    public static void runOnSlave(Runnable runnable) {
        runOnSlave(() -> {
            runnable.run();
            return null;
        });
    }

    /**
     * 在 master（MySQL，平台系统表）数据源上执行。
     *
     * <p>业务读平台用户目录时用：平台用户表不在 emg schema 里，
     * 若沿用 SLAVE 会连到 PostgreSQL 并报表不存在。</p>
     *
     * @param supplier 业务逻辑
     * @param <T>      返回类型
     * @return 执行结果
     */
    public static <T> T runOnMaster(Supplier<T> supplier) {
        String previous = DynamicDataSourceContextHolder.getDataSourceType();
        DynamicDataSourceContextHolder.setDataSourceType(DataSourceType.MASTER.name());
        try {
            return supplier.get();
        } finally {
            if (previous == null) {
                DynamicDataSourceContextHolder.clearDataSourceType();
            } else {
                DynamicDataSourceContextHolder.setDataSourceType(previous);
            }
        }
    }
}
