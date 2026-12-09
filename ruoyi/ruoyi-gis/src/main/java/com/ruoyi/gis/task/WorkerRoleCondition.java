package com.ruoyi.gis.task;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * worker 角色条件。
 *
 * <p>依据：详细设计 §3.1。app 与 worker 共用同一镜像，通过 {@code gis.role} 区分：
 * app 只提供 HTTP 接口，worker 只拉取并执行任务。任务派发器只在 worker 角色装配，
 * 避免 app 副本也在抢任务。</p>
 *
 * @author 项目实施组
 */
public class WorkerRoleCondition implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        String role = context.getEnvironment().getProperty("gis.role", "app");
        return "worker".equalsIgnoreCase(role);
    }
}
