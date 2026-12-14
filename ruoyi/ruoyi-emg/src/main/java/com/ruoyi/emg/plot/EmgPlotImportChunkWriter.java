package com.ruoyi.emg.plot;

import com.ruoyi.emg.domain.dto.EmgEventAppendCmd;
import com.ruoyi.emg.domain.entity.EmgPlot;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.enums.EmgPlotOpType;
import com.ruoyi.emg.log.EmgRoomEventService;
import com.ruoyi.emg.mapper.EmgPlotMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 导入分块写入器（API-E311「每 200 条提交一次」的落点）。
 *
 * <h3>为什么单独一个 Bean</h3>
 * 详设 §6.5 要求导入「每 200 条提交一次」，而导入主流程必须是<b>多个</b>事务：
 * 主流程方法若标 {@code @Transactional}，整份文件会变成一个长事务，分批就没有意义。
 * 若在主流程里用 {@code TransactionTemplate}，事务边界与业务分块逻辑混在一起；
 * 更常见的写法是「主流程调用自身 {@code writeChunk}」——自调用不经过 Spring 代理，
 * {@code @Transactional} 静默失效，表现为「看起来分批了，其实还是一个事务」。
 * 拆成独立 Bean 后，调用必然经过代理，事务边界可被单测用注解断言固定下来。</p>
 *
 * <h3>为什么逐条留痕但不广播</h3>
 * 每条图形都要有自己的 seq（回放要按序号重放导入的每一笔），所以每条都调用
 * {@code EmgRoomEventService.append}；但 append 的 wsType 传 null，
 * 由导入主流程在最后统一广播一条汇总 PLOT_ADD（§6.5「导入完成后统一取一批序号并广播，
 * 避免逐条广播造成风暴」）。这是在不自建序号、不绕过唯一入口的前提下，
 * 同时满足「逐条留痕」与「批量广播」的唯一做法。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgPlotImportChunkWriter {

    private final EmgPlotMapper plotMapper;
    private final EmgRoomEventService eventService;

    /**
     * 构造写入器。
     *
     * @param plotMapper   图形 Mapper
     * @param eventService 事件服务（唯一取号 + 留痕入口）
     */
    public EmgPlotImportChunkWriter(EmgPlotMapper plotMapper, EmgRoomEventService eventService) {
        this.plotMapper = plotMapper;
        this.eventService = eventService;
    }

    /**
     * 在一个独立事务内写入一批图形并逐条留痕（不广播）。
     *
     * @param room         房间
     * @param rows         待写入行（图形 + 留痕快照）
     * @param operatorId   操作人用户 ID
     * @param operatorName 操作人姓名
     * @return 与本批图形一一对应的序号
     * @throws RuntimeException 任一图形写入失败时整批回滚（调用方退化为逐条重试）
     */
    @Transactional(rollbackFor = Exception.class)
    public List<Long> insertChunk(EmgRoom room, List<ImportRow> rows, Long operatorId, String operatorName) {
        List<Long> seqs = new ArrayList<>(rows == null ? 0 : rows.size());
        if (rows == null) {
            return seqs;
        }
        for (ImportRow row : rows) {
            plotMapper.insert(row.plot());
            seqs.add(eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(),
                    row.plot().getPlotId(), EmgPlotOpType.CREATE, operatorId, operatorName,
                    null, row.afterJson(), null, null)));
        }
        return seqs;
    }

    /**
     * 在一个独立事务内写入单条图形并留痕（分批失败后的逐条降级路径）。
     *
     * @param room         房间
     * @param row          待写入行
     * @param operatorId   操作人用户 ID
     * @param operatorName 操作人姓名
     * @return 本条的序号
     * @throws RuntimeException 写入或留痕失败时抛出
     */
    @Transactional(rollbackFor = Exception.class)
    public long insertOne(EmgRoom room, ImportRow row, Long operatorId, String operatorName) {
        plotMapper.insert(row.plot());
        return eventService.append(new EmgEventAppendCmd(room.getRoomId(), room.getRoomNo(),
                row.plot().getPlotId(), EmgPlotOpType.CREATE, operatorId, operatorName,
                null, row.afterJson(), null, null));
    }

    /**
     * 导入行：实体 + 留痕快照。
     *
     * <p>快照在服务层生成后传进来，而不是在写入器里重新序列化：写入器只负责
     * 「落库 + 留痕」两件事，把序列化留在服务层能让快照内容与单条新增接口完全一致
     * （同一条图形无论是交互新增还是导入，留痕里的 after 字段结构必须相同）。</p>
     *
     * @param plot      图形实体（几何已规范化）
     * @param afterJson 新增快照 JSON
     *
     * @author 项目实施组
     */
    public record ImportRow(EmgPlot plot, String afterJson) {
    }
}
