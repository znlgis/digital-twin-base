package com.ruoyi.emg.domain.vo;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 房间详情出参（API-E102，详设 §6.3 表 6-5）。
 *
 * <p>字段一次性返回工作台首屏所需的一切：房间元信息、当前成员数、我的权限档。
 * 刻意不返回成员列表与图形列表——那两个走 E201 与 E301 分页接口，
 * 详情接口若顺带返回，50 人的房间会让单次响应膨胀到几百 KB。</p>
 *
 * @param roomNo      房间号
 * @param eventName   事件名称
 * @param eventType   事件类型编码
 * @param status      房间状态
 * @param statusLabel 状态中文名，避免前端再维护一份字典
 * @param expireAt    到期时间
 * @param ownerId     房主用户 ID
 * @param maxMembers  成员上限
 * @param templateId  模板 ID，可空
 * @param mapView     初始视图对象，可空
 * @param createTime  创建时间
 * @param memberCount 当前在册成员数
 * @param myPerm      当前请求者的权限档；非成员时为 null（由 Controller 统一拒绝非成员访问，正常不会出现）
 *
 * @author 项目实施组
 */
public record EmgRoomDetailVo(String roomNo, String eventName, String eventType, String status, String statusLabel,
                              OffsetDateTime expireAt, Long ownerId, Integer maxMembers, Long templateId,
                              Map<String, Object> mapView, OffsetDateTime createTime, int memberCount,
                              String myPerm) {
}
