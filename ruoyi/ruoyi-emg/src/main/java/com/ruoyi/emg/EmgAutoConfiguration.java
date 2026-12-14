package com.ruoyi.emg;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/**
 * 业务模块装配开关。
 *
 * <p>依据：V1.3 §4.9.3 / V1.2 §2.12.3——纯平台部署时不加载任何业务类，
 * 业务类只在本开关打开时进入 Spring 容器。</p>
 *
 * <p>三种启动形态：</p>
 * <ul>
 *   <li>平台单跑：{@code --emg.enabled=false}（默认），本类不装配；</li>
 *   <li>平台与业务同跑：{@code --emg.enabled=true}，装配 {@code com.ruoyi.emg} 下全部组件；</li>
 *   <li>业务独立部署：{@code --spring.profiles.active=biz}，由独立启动类加载。</li>
 * </ul>
 *
 * <p><b>为什么不放在 ruoyi-admin 里扫描</b>：启动模块若直接 {@code @ComponentScan("com.ruoyi.emg")}，
 * 关闭开关也仍会实例化业务 Bean，等于开关无效；必须由业务模块自己带条件装配。</p>
 *
 * @author 项目实施组
 */
@Configuration
@ConditionalOnProperty(name = "emg.enabled", havingValue = "true")
@ComponentScan(basePackages = "com.ruoyi.emg")
public class EmgAutoConfiguration {
}
