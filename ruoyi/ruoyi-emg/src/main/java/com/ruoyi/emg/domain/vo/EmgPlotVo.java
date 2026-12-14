package com.ruoyi.emg.domain.vo;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 图形出参（API-E301 行、PLOT_ADD 载荷、6013 最新版本内容共用）。
 *
 * <p>依据：详设 V1.0 §4.1 代码 4-1。geom/style 用 {@link JsonNode} 原样透出：这两个字段是
 * 前端渲染契约，服务端只做合法性校验不做结构翻译，转成 Map 再序列化只会多一次拷贝，
 * 且会把 jsonb 内未知的扩展字段丢掉（§4.2「未知字段忽略而不报错」）。</p>
 *
 * <p>同一结构被三处复用（分页、实时消息、冲突响应），避免出现「列表里的图形」与
 * 「冲突返回的图形」字段不一致——前端处理冲突时代码要复用同一份渲染逻辑。</p>
 *
 * @param plotId    图形 UUID
 * @param plotType  图形类型
 * @param geom      几何 GeoJSON
 * @param style     样式对象
 * @param iconId    图标 ID，可空
 * @param textId    文本模板 ID，可空
 * @param zindex    层级
 * @param locked    是否锁定
 * @param visible   默认可见标记
 * @param permScope 权限作用域
 * @param cardTplId 卡片模板 ID，可空
 * @param versionNo 版本号
 * @param createdBy 创建人
 * @param createTime 创建时间
 * @param updateTime 最后修改时间，可空
 *
 * @author 项目实施组
 */
public record EmgPlotVo(UUID plotId, String plotType, JsonNode geom, JsonNode style, Long iconId, Long textId,
                        Integer zindex, Boolean locked, Boolean visible, String permScope, Long cardTplId,
                        Integer versionNo, Long createdBy, OffsetDateTime createTime, OffsetDateTime updateTime) {
}
