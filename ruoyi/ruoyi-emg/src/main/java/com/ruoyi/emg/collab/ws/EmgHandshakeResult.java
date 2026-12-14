package com.ruoyi.emg.collab.ws;

import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.security.EmgLoginIdentity;

/**
 * 握手校验结果。
 *
 * <p>把「是否放行 + HTTP 状态 + 业务码 + 身份」收成一个值对象：拦截器拿到结果后
 * 只做两件事（放行则写会话属性，拒绝则设状态码并返回 false），
 * 判定逻辑与传输细节分离，便于单测覆盖全部分支。</p>
 *
 * <p><b>为什么拒绝时也要带业务码</b>：WebSocket 握手失败时浏览器只能拿到
 * 「连接关闭」，看不到响应体；把业务码写进响应的 {@code X-Emg-Error-Code} 头，
 * 前端在 {@code onerror} 里才能区分「没登录」与「不在房间中」，
 * 从而给出「重新登录」还是「申请加入」的正确引导。</p>
 *
 * @param accepted   是否放行
 * @param httpStatus 拒绝时返回的 HTTP 状态
 * @param errorCode  拒绝时的业务码
 * @param message    拒绝时的提示
 * @param identity   放行时的登录身份
 * @param clientId   客户端标识
 * @param lastSeq    客户端已收到的最大序号
 *
 * @author 项目实施组
 */
public record EmgHandshakeResult(boolean accepted, int httpStatus, EmgErrorCode errorCode, String message,
                                 EmgLoginIdentity identity, String clientId, long lastSeq) {

    /** 拒绝时回写业务码的响应头 */
    public static final String ERROR_CODE_HEADER = "X-Emg-Error-Code";

    /**
     * 放行结果。
     *
     * @param identity 登录身份
     * @param clientId 客户端标识
     * @param lastSeq  已收到的最大序号
     * @return 放行结果
     */
    public static EmgHandshakeResult accept(EmgLoginIdentity identity, String clientId, long lastSeq) {
        return new EmgHandshakeResult(true, 200, null, "ok", identity, clientId, lastSeq);
    }

    /**
     * 拒绝结果。
     *
     * @param httpStatus HTTP 状态
     * @param errorCode  业务码
     * @param message    提示
     * @return 拒绝结果
     */
    public static EmgHandshakeResult reject(int httpStatus, EmgErrorCode errorCode, String message) {
        return new EmgHandshakeResult(false, httpStatus, errorCode, message, null, null, 0L);
    }
}
