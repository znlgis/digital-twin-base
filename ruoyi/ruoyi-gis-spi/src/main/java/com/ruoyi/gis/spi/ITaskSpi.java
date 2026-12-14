package com.ruoyi.gis.spi;

import com.ruoyi.gis.spi.dto.*;
import com.ruoyi.gis.spi.exception.SpiException;

/**
 * 异步任务契约：提交与状态查询。
 *
 * <p>批量写与文件操作必须走本接口异步执行，不得在业务事务内长时间阻塞</p>
 * <p>（V1.2 §3.11.2）。</p>
 *
 * <p>接口编号 SPI-09；约定超时 3 秒（V1.2 §6.15.2 表 6-10）。</p>
 *
 * <p><b>实现约定</b>：实现类在平台实现模块（ruoyi-gis）内以 @Service 暴露，
 * 业务模块通过构造器注入使用；同进程时为本地实现，独立部署时替换为 HTTP 适配器，
 * 业务代码不感知差异（V1.2 §3.11.1）。</p>
 *
 * <p><b>异常约定</b>：只抛 {@link SpiException}（业务错误码）与
 * {@link IllegalArgumentException}（参数非法），不抛受检异常、不吞异常。</p>
 *
 * @author 项目实施组
 */
public interface ITaskSpi {


    /**
     * 提交异步任务。
     *
     * @param cmd 任务类型与参数
     * @return 任务 ID
     * @throws SpiException 任务类型非法（2010）或数据库异常（5001）
     */
    Long submit(TaskSubmitCmd cmd);

    /**
     * 查询任务状态。
     *
     * @param taskId 任务 ID
     * @return 任务状态，不存在时返回 null
     */
    TaskStateVO state(Long taskId);
}
