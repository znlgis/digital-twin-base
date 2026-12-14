package com.ruoyi.gis.spi.dto;

/**
 * 字典项（SPI-12 IDictSpi#items 出参）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class DictItem {

    /** 字典类型，如 emg_event_type */
    private final String dictType;
    /** 字典值 */
    private final String dictValue;
    /** 显示名 */
    private final String dictLabel;
    /** 排序号 */
    private final Integer dictSort;
    /** 状态：0 正常 / 1 停用 */
    private final String status;

    public DictItem(String dictType, String dictValue, String dictLabel, Integer dictSort, String status) {
        if (dictType == null || dictType.isEmpty()) { throw new IllegalArgumentException("dictType 不能为空"); }
        if (dictValue == null || dictValue.isEmpty()) { throw new IllegalArgumentException("dictValue 不能为空"); }
        if (dictLabel == null || dictLabel.isEmpty()) { throw new IllegalArgumentException("dictLabel 不能为空"); }
        this.dictType = dictType;
        this.dictValue = dictValue;
        this.dictLabel = dictLabel;
        this.dictSort = dictSort;
        this.status = status;
    }

    public String getDictType() { return dictType; }
    public String getDictValue() { return dictValue; }
    public String getDictLabel() { return dictLabel; }
    public Integer getDictSort() { return dictSort; }
    public String getStatus() { return status; }
}
