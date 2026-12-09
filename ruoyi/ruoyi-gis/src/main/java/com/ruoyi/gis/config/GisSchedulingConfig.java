package com.ruoyi.gis.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 任务调度开关（仅 worker 角色）。
 *
 * <h3>为什么需要这个类</h3>
 * RuoYi 官方工程使用 <b>Quartz</b>（ruoyi-quartz 模块）做定时任务，
 * 主类上没有 {@code @EnableScheduling}，因此 Spring 的 {@code @Scheduled}
 * 注解默认<b>不会生效</b>——{@link com.ruoyi.gis.task.TaskDispatcher#dispatch()}
 * 会静默不执行，任务永远停在 PENDING。
 *
 * <p>这里用配置类显式开启，且只在 {@code gis.role=worker} 时装配，
 * 避免 app 副本也去拉取任务。</p>
 *
 * @author 项目实施组
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "gis.role", havingValue = "worker")
public class GisSchedulingConfig {
}
