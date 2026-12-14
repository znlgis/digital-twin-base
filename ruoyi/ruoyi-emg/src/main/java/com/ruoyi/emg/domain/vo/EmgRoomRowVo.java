package com.ruoyi.emg.domain.vo;

import java.time.OffsetDateTime;

/**
 * 房间分页行（API-E107）。
 *
 * <p>管理端列表只要展示信息，不含初始视图与模板结构：列表一页最多 100 行，
 * 每行带一份视图 JSON 会让首屏响应无谓翻倍。</p>
 *
 * @param roomNo      房间号
 * @param eventName   事件名称
 * @param eventType   事件类型编码
 * @param status      房间状态
 * @param statusLabel 状态中文名
 * @param expireAt    到期时间
 * @param ownerId     房主用户 ID
 * @param maxMembers  成员上限
 * @param createTime  创建时间
 * @param myPerm      我在该房间的权限档
 *
 * @author 项目实施组
 */
public record EmgRoomRowVo(String roomNo, String eventName, String eventType, String status, String statusLabel,
                           OffsetDateTime expireAt, Long ownerId, Integer maxMembers, OffsetDateTime createTime,
                           String myPerm) {
}
