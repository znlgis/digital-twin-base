package com.ruoyi.emg.domain.enums;

/**
 * 方案物化状态。
 *
 * <p>依据：详设 §8.6 末段「物化失败保留物化标记为待重试，由运维在管理端手工触发，
 * 避免重复创建图层」。因此失败是<b>持久状态</b>而不是只抛异常：异常给当次调用方，
 * 状态给运维与重试入口。重试时若能读到上次注册成功的图层 ID 就复用，避免重复建层。</p>
 *
 * @author 项目实施组
 */
public enum EmgMaterializeStatus {

    /** 未物化 */
    NONE,

    /** 物化成功 */
    SUCCESS,

    /** 物化失败，可重试（保留 materialize_layer_id 以便复用图层） */
    FAILED
}
