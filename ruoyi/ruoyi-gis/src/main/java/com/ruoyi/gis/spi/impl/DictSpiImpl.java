package com.ruoyi.gis.spi.impl;

import com.ruoyi.gis.spi.IDictSpi;
import com.ruoyi.gis.spi.dto.DictItem;
import com.ruoyi.common.core.domain.entity.SysDictData;
import com.ruoyi.system.service.ISysDictTypeService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * SPI-12 字典契约实现。
 *
 * <p>读 RuoYi 统一字典（{@code sys_dict_type / sys_dict_data}）。
 * 业务字典类型用 {@code emg_} 前缀，与平台 {@code gis_} 前缀并存但互不混用。</p>
 *
 * @author 项目实施组
 */
@Service
public class DictSpiImpl implements IDictSpi {

    private final ISysDictTypeService dictTypeService;

    public DictSpiImpl(ISysDictTypeService dictTypeService) {
        this.dictTypeService = dictTypeService;
    }

    @Override
    public List<DictItem> items(String dictType) {
        if (dictType == null || dictType.isBlank()) {
            throw new IllegalArgumentException("dictType 不能为空");
        }
        List<SysDictData> rows = SpiExceptionMapper.call(
                () -> dictTypeService.selectDictDataByType(dictType));
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyList();
        }
        List<DictItem> out = new ArrayList<>(rows.size());
        for (SysDictData d : rows) {
            out.add(new DictItem(d.getDictType(), d.getDictValue(), d.getDictLabel(),
                    d.getDictSort() == null ? null : d.getDictSort().intValue(), d.getStatus()));
        }
        return out;
    }
}