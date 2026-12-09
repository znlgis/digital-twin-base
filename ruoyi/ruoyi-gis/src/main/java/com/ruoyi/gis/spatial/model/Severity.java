package com.ruoyi.gis.spatial.model;

/**
 * 几何校验问题级别。
 *
 * @author 项目实施组
 */
public enum Severity {

    /** 可自动修复，不影响入库 */
    WARN,
    /** 不可入库，必须人工处理 */
    ERROR;

    /**
     * 是否阻断入库。
     *
     * @return true 表示阻断
     */
    public boolean isBlocking() {
        return this == ERROR;
    }
}
