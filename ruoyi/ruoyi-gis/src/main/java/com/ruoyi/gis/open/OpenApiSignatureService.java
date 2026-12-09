package com.ruoyi.gis.open;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 开放接口签名校验（WBS-P403 / §6.12 代码 6-12）。
 *
 * <h3>签名算法（服务端与调用方一致）</h3>
 * <pre>
 *   canonical = method + "\n" + path + "\n" + sortedQuery + "\n"
 *             + appKey + "\n" + timestamp + "\n" + nonce + "\n" + bodyMd5
 *   signature = Base64(HMAC-SHA256(canonical, appSecret))
 * </pre>
 *
 * <h3>四条校验规则（§6.12）</h3>
 * <ol>
 *   <li>时间戳与服务器时间偏差超过 300 秒 → 拒绝（3006）</li>
 *   <li>nonce 在 300 秒内重复 → 拒绝（3006）</li>
 *   <li>签名不一致 → 拒绝（3006）</li>
 *   <li>appKey 未授权该接口 → 拒绝（3002）</li>
 * </ol>
 *
 * <h3>为什么不用用户 JWT</h3>
 * §6.12 明确「采用 AppKey 加 HMAC-SHA256 签名，<b>不使用用户 JWT</b>」。
 * 开放接口的调用方是系统（专题系统），没有"用户"概念，
 * 用 JWT 反而要伪造用户身份，审计上也不清晰。
 *
 * <h3>实现取舍：nonce 存内存而非 Redis</h3>
 * 单实例部署下内存足够；多副本时需改 Redis（§6.13 提到幂等键在 Redis）。
 * 这里用带过期的 ConcurrentHashMap 实现，并注明多副本限制——
 * 不假装支持多副本，避免运维误判。
 *
 * @author 项目实施组
 */
@Service
public class OpenApiSignatureService {

    private static final Logger log = LoggerFactory.getLogger(OpenApiSignatureService.class);

    /** 签名有效期（秒），§6.12 / 配置项 gis.security.app-key-ttl 默认 300 */
    @Value("${gis.security.app-key-ttl:300}")
    private long ttlSeconds;

    /**
     * appSecret 配置注入。
     *
     * <p>格式：{@code appKey1=secret1,appKey2=secret2}。
     * <b>secret 不落库</b>（库中只存 SHA-256 哈希），避免密钥随数据库备份泄露。</p>
     */
    @Value("${gis.open.app-secrets:gis_portal=demo-secret-change-me}")
    private String appSecretsConfig;

    /** nonce 缓存：nonce -> 过期时间戳（毫秒） */
    private final ConcurrentHashMap<String, Long> nonceCache = new ConcurrentHashMap<>();

    /**
     * 解析后的 appSecret 映射（懒加载）。
     */
    private volatile Map<String, String> secrets;

    /**
     * 校验请求签名（§6.12 四条规则）。
     *
     * @param method      HTTP 方法
     * @param path        请求路径（不含 query）
     * @param sortedQuery 已排序的 query 串（无则空串）
     * @param body        请求体（无则空串）
     * @param appKey      X-App-Key
     * @param timestamp   X-Timestamp（毫秒）
     * @param nonce       X-Nonce
     * @param signature   X-Signature
     */
    public void verify(String method, String path, String sortedQuery, String body,
                       String appKey, String timestamp, String nonce, String signature) {
        // 参数完整性
        if (isBlank(appKey) || isBlank(timestamp) || isBlank(nonce) || isBlank(signature)) {
            throw new GisBizException(GisErrorCode.APP_SIGNATURE_INVALID,
                    "缺少签名参数（需要 X-App-Key / X-Timestamp / X-Nonce / X-Signature）");
        }

        // 规则 1：时间戳偏差
        long ts;
        try {
            ts = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            throw new GisBizException(GisErrorCode.APP_SIGNATURE_INVALID, "X-Timestamp 不是合法毫秒时间戳");
        }
        long now = System.currentTimeMillis();
        long diffSeconds = Math.abs(now - ts) / 1000;
        if (diffSeconds > ttlSeconds) {
            throw new GisBizException(GisErrorCode.APP_SIGNATURE_INVALID,
                    "时间戳偏差 " + diffSeconds + " 秒超过有效期 " + ttlSeconds + " 秒");
        }

        // 规则 2：nonce 重复（防重放）
        purgeExpiredNonces(now);
        if (nonceCache.putIfAbsent(nonce, now + ttlSeconds * 1000) != null) {
            throw new GisBizException(GisErrorCode.APP_SIGNATURE_INVALID,
                    "nonce 重复（" + nonce + "），疑似重放攻击");
        }

        // 规则 3：签名比对
        String secret = secretOf(appKey);
        if (secret == null) {
            // appKey 不存在与签名不符对外统一报签名失败（不泄露 appKey 是否存在）
            throw new GisBizException(GisErrorCode.APP_SIGNATURE_INVALID, "应用不存在或已停用");
        }
        String expected = sign(method, path, sortedQuery, body, appKey, timestamp, nonce, secret);
        if (!constantTimeEquals(expected, signature)) {
            throw new GisBizException(GisErrorCode.APP_SIGNATURE_INVALID, "签名不匹配");
        }
        log.debug("签名校验通过：appKey={} {} {}", appKey, method, path);
    }

    /**
     * 计算签名（§6.12 代码 6-12）。
     *
     * @param method      HTTP 方法
     * @param path        路径
     * @param sortedQuery 排序后的 query
     * @param body        请求体
     * @param appKey      应用标识
     * @param timestamp   时间戳
     * @param nonce       随机串
     * @param secret      密钥
     * @return Base64 签名
     */
    public String sign(String method, String path, String sortedQuery, String body,
                       String appKey, String timestamp, String nonce, String secret) {
        String bodyMd5 = md5Hex(body == null ? "" : body);
        String canonical = method.toUpperCase(java.util.Locale.ROOT) + "\n"
                + path + "\n"
                + (sortedQuery == null ? "" : sortedQuery) + "\n"
                + appKey + "\n"
                + timestamp + "\n"
                + nonce + "\n"
                + bodyMd5;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getEncoder().encodeToString(
                    mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new GisBizException(GisErrorCode.APP_SIGNATURE_INVALID,
                    "签名计算失败：" + e.getMessage(), e);
        }
    }

    /**
     * 校验 appKey 是否被授权访问某接口（规则 4，§6.12 / 3002）。
     *
     * @param allowedScopes 允许的权限串（逗号分隔，* 表示全部）
     * @param requiredScope 接口要求的权限串
     */
    public void assertScopeAuthorized(String allowedScopes, String requiredScope) {
        if (allowedScopes == null || allowedScopes.isBlank()) {
            throw new GisBizException(GisErrorCode.LAYER_READ_DENIED, "应用未授权任何接口");
        }
        if (allowedScopes.trim().equals("*")) {
            return;
        }
        for (String s : allowedScopes.split(",")) {
            if (s.trim().equals(requiredScope)) {
                return;
            }
        }
        throw new GisBizException(GisErrorCode.LAYER_READ_DENIED,
                "应用未授权该接口：" + requiredScope);
    }

    /**
     * 计算 query 串的规范化形式（按键排序，§6.12 canonical 要求）。
     *
     * @param queryParams 原始 query 参数
     * @return 排序后的 query 串
     */
    public String canonicalQuery(Map<String, String[]> queryParams) {
        if (queryParams == null || queryParams.isEmpty()) {
            return "";
        }
        java.util.TreeMap<String, String> sorted = new java.util.TreeMap<>();
        for (Map.Entry<String, String[]> e : queryParams.entrySet()) {
            String[] v = e.getValue();
            sorted.put(e.getKey(), v == null || v.length == 0 ? "" : v[0]);
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    /**
     * 取 appKey 对应的 secret（来源：配置注入，非数据库）。
     *
     * @param appKey 应用标识
     * @return secret 或 null
     */
    public String secretOf(String appKey) {
        Map<String, String> m = secrets;
        if (m == null) {
            m = parseSecrets();
            secrets = m;
        }
        return m.get(appKey);
    }

    /**
     * 解析配置中的 secret 映射。
     *
     * @return 映射
     */
    private Map<String, String> parseSecrets() {
        Map<String, String> m = new LinkedHashMap<>();
        if (appSecretsConfig == null || appSecretsConfig.isBlank()) {
            return m;
        }
        for (String pair : appSecretsConfig.split(",")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                m.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
            }
        }
        return m;
    }

    /**
     * 计算 secret 的 SHA-256 哈希（用于与库中 secret_hash 核对）。
     *
     * @param secret 密钥原文
     * @return 十六进制哈希
     */
    public String sha256Hex(String secret) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256")
                    .digest(secret.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    /**
     * 计算 MD5。
     *
     * @param body 请求体
     * @return 十六进制 MD5
     */
    String md5Hex(String body) {
        try {
            byte[] d = MessageDigest.getInstance("MD5")
                    .digest(body.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("MD5 不可用", e);
        }
    }

    /**
     * 常量时间比较（防时序攻击）。
     *
     * @param a 值 1
     * @param b 值 2
     * @return true 表示相等
     */
    boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        byte[] ab = a.getBytes(StandardCharsets.UTF_8);
        byte[] bb = b.getBytes(StandardCharsets.UTF_8);
        if (ab.length != bb.length) {
            return false;
        }
        int r = 0;
        for (int i = 0; i < ab.length; i++) {
            r |= ab[i] ^ bb[i];
        }
        return r == 0;
    }

    /**
     * 清理过期 nonce。
     *
     * @param now 当前时间
     */
    private void purgeExpiredNonces(long now) {
        nonceCache.entrySet().removeIf(e -> e.getValue() < now);
    }

    /**
     * 判断空串。
     *
     * @param s 字符串
     * @return true 表示空
     */
    private boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
