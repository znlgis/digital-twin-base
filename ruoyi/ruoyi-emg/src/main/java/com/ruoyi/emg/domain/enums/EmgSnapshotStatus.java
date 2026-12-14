package com.ruoyi.emg.domain.enums;

/**
 * 版本快照文件状态。
 *
 * <p>依据：详设 §8.6 表 8-7 第 5—6 步与表 8-8「快照上传失败 → 标记待补，允许下载为空」。
 * 三档的语义是「文件在对象存储里可用吗」，与版本本身是否可读无关：
 * 版本详情的正文在库内（见 E1_4 脚本头取舍 2），因此 PENDING/FAILED 不影响查看与回放。</p>
 *
 * @author 项目实施组
 */
public enum EmgSnapshotStatus {

    /** 待上传或待补：归档已完成、文件尚未就绪 */
    PENDING,

    /** 已就绪：对象存储回读校验通过 */
    READY,

    /** 校验失败：字节数或摘要不符，需重传 */
    FAILED
}
