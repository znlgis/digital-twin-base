package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.log.EmgCompensationRecorder;
import com.ruoyi.gis.spi.IDictSpi;
import com.ruoyi.gis.spi.dto.DictItem;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * SPI-12 平台字典适配器。
 *
 * <p>依据：表 3-2——超时 2 秒、只读重试 1 次、失败「使用本地缓存快照」。
 * 字典是读多写少、且允许短暂陈旧的数据：平台字典服务抖动时，
 * 用 10 分钟内的快照继续工作，比让建房、标绘直接失败合理得多（§3.6 表 3-6）。</p>
 *
 * <p><b>为什么缓存放在适配器而不是 Redis</b>：字典变更频率极低（管理端维护），
 * 且每个实例缓存一份不会不一致到影响业务；放 Redis 会多一次网络往返，
 * 在「平台已经抖动」的场景下反而增加失败面。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgDictSpiAdapter extends AbstractEmgSpiAdapter {

    /** 本地快照有效期，对齐 §3.6 表 3-6「事件类型字典 本地 10 分钟」 */
    private static final Duration CACHE_TTL = Duration.ofMinutes(10);

    private final ObjectProvider<IDictSpi> dictSpiProvider;

    /** dictType -> 快照 */
    private final Map<String, Snapshot> cache = new ConcurrentHashMap<>();

    /**
     * 构造适配器。
     *
     * @param invoker              SPI 执行器
     * @param compensationRecorder 待补偿登记器
     * @param dictSpiProvider      平台字典契约实现，可缺失
     */
    public EmgDictSpiAdapter(EmgSpiInvoker invoker, EmgCompensationRecorder compensationRecorder,
                             ObjectProvider<IDictSpi> dictSpiProvider) {
        super(invoker, compensationRecorder);
        this.dictSpiProvider = dictSpiProvider;
    }

    /**
     * 读取字典项。
     *
     * @param dictType 字典类型
     * @return 字典项列表；平台不可用时返回本地快照，无快照返回空集合
     */
    public List<DictItem> items(String dictType) {
        if (dictType == null || dictType.isBlank()) {
            return List.of();
        }
        Snapshot cached = cache.get(dictType);
        if (cached != null && cached.fresh()) {
            return cached.items();
        }
        IDictSpi spi = spiOrNull(dictSpiProvider);
        if (spi == null) {
            return cached == null ? List.of() : cached.items();
        }
        List<DictItem> items = callOrFallback(EmgSpiCallPolicy.DICT, true, "平台字典读取",
                () -> spi.items(dictType), () -> cached == null ? List.of() : cached.items());
        if (items != null && !items.isEmpty()) {
            cache.put(dictType, new Snapshot(List.copyOf(items), Instant.now()));
        }
        return items == null ? List.of() : items;
    }

    /**
     * 清空本地快照（字典变更事件或运维手工刷新时调用）。
     *
     * @param dictType 字典类型；为空表示全部清空
     */
    public void invalidate(String dictType) {
        if (dictType == null || dictType.isBlank()) {
            cache.clear();
        } else {
            cache.remove(dictType);
        }
    }

    /**
     * 本地快照。
     *
     * @param items     字典项
     * @param cachedAt  缓存时间
     */
    private record Snapshot(List<DictItem> items, Instant cachedAt) {

        /**
         * 是否仍在有效期内。
         *
         * @return 有效返回 true
         */
        boolean fresh() {
            return cachedAt.plus(CACHE_TTL).isAfter(Instant.now());
        }
    }
}
