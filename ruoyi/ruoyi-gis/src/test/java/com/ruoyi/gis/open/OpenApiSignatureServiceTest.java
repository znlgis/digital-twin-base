package com.ruoyi.gis.open;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 开放接口签名校验（§6.12 代码 6-12）。
 *
 * <p>四条规则：时间戳偏差、nonce 重复、签名不一致、接口未授权。</p>
 *
 * @author 项目实施组
 */
class OpenApiSignatureServiceTest {

    private static final String APP_KEY = "test_app";
    private static final String SECRET = "test-secret";

    /**
     * 构造已注入配置的服务实例。
     *
     * @return 服务
     */
    private OpenApiSignatureService service() {
        OpenApiSignatureService s = new OpenApiSignatureService();
        set(s, "ttlSeconds", 300L);
        set(s, "appSecretsConfig", APP_KEY + "=" + SECRET);
        return s;
    }

    /**
     * 反射设置字段（模拟 @Value 注入）。
     *
     * @param o    对象
     * @param name 字段
     * @param v    值
     */
    private static void set(Object o, String name, Object v) {
        try {
            Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            f.set(o, v);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("P403-1 签名算法：相同输入产生相同签名")
    void signIsDeterministic() {
        OpenApiSignatureService s = service();
        String a = s.sign("GET", "/api/open/v1/layers", "pageNum=1", "", APP_KEY, "1733721600000", "nonce1", SECRET);
        String b = s.sign("GET", "/api/open/v1/layers", "pageNum=1", "", APP_KEY, "1733721600000", "nonce1", SECRET);
        assertThat(a).isEqualTo(b);
        assertThat(a).isNotBlank();
    }

    @Test
    @DisplayName("P403-2 签名算法：任一参数变化签名即变")
    void signChangesWithInput() {
        OpenApiSignatureService s = service();
        String base = s.sign("GET", "/api/open/v1/layers", "", "", APP_KEY, "1733721600000", "n1", SECRET);
        // 方法变化
        assertThat(s.sign("POST", "/api/open/v1/layers", "", "", APP_KEY, "1733721600000", "n1", SECRET))
                .isNotEqualTo(base);
        // 路径变化
        assertThat(s.sign("GET", "/api/open/v1/tasks", "", "", APP_KEY, "1733721600000", "n1", SECRET))
                .isNotEqualTo(base);
        // nonce 变化
        assertThat(s.sign("GET", "/api/open/v1/layers", "", "", APP_KEY, "1733721600000", "n2", SECRET))
                .isNotEqualTo(base);
        // body 变化
        assertThat(s.sign("GET", "/api/open/v1/layers", "", "{\"a\":1}", APP_KEY, "1733721600000", "n1", SECRET))
                .isNotEqualTo(base);
    }

    @Test
    @DisplayName("P403-3 规则1：时间戳偏差超 300 秒被拒（3006）")
    void staleTimestampRejected() {
        OpenApiSignatureService s = service();
        long old = System.currentTimeMillis() - 400_000;
        String sig = s.sign("GET", "/api/p", "", "", APP_KEY, String.valueOf(old), "n", SECRET);
        assertThatThrownBy(() -> s.verify("GET", "/api/p", "", "", APP_KEY, String.valueOf(old), "n", sig))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.APP_SIGNATURE_INVALID));
    }

    @Test
    @DisplayName("P403-4 规则2：nonce 重复被拒（防重放）")
    void replayNonceRejected() {
        OpenApiSignatureService s = service();
        String ts = String.valueOf(System.currentTimeMillis());
        String sig = s.sign("GET", "/api/p", "", "", APP_KEY, ts, "same-nonce", SECRET);
        // 第一次通过
        s.verify("GET", "/api/p", "", "", APP_KEY, ts, "same-nonce", sig);
        // 第二次相同 nonce → 拒绝
        assertThatThrownBy(() -> s.verify("GET", "/api/p", "", "", APP_KEY, ts, "same-nonce", sig))
                .isInstanceOf(GisBizException.class)
                .hasMessageContaining("重放");
    }

    @Test
    @DisplayName("P403-5 规则3：签名不一致被拒")
    void wrongSignatureRejected() {
        OpenApiSignatureService s = service();
        String ts = String.valueOf(System.currentTimeMillis());
        assertThatThrownBy(() -> s.verify("GET", "/api/p", "", "", APP_KEY, ts, "n", "wrong-signature"))
                .isInstanceOf(GisBizException.class)
                .hasMessageContaining("签名不匹配");
    }

    @Test
    @DisplayName("P403-6 规则3：未知 appKey 被拒")
    void unknownAppKeyRejected() {
        OpenApiSignatureService s = service();
        String ts = String.valueOf(System.currentTimeMillis());
        assertThatThrownBy(() -> s.verify("GET", "/api/p", "", "", "unknown_app", ts, "n", "sig"))
                .isInstanceOf(GisBizException.class);
    }

    @Test
    @DisplayName("P403-7 缺少签名参数被拒")
    void missingHeadersRejected() {
        OpenApiSignatureService s = service();
        assertThatThrownBy(() -> s.verify("GET", "/api/p", "", "", null, "1", "n", "sig"))
                .isInstanceOf(GisBizException.class)
                .hasMessageContaining("缺少签名参数");
    }

    @Test
    @DisplayName("P403-8 规则4：scope 未授权被拒（3002）")
    void scopeNotAuthorizedRejected() {
        OpenApiSignatureService s = service();
        // 只授权了 layer:list
        s.assertScopeAuthorized("open:layer:list", "open:layer:list");
        assertThatThrownBy(() -> s.assertScopeAuthorized("open:layer:list", "open:task:add"))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.LAYER_READ_DENIED));
    }

    @Test
    @DisplayName("P403-9 规则4：* 表示全部授权")
    void wildcardScopeAuthorized() {
        OpenApiSignatureService s = service();
        s.assertScopeAuthorized("*", "open:task:add");
        s.assertScopeAuthorized("open:layer:list,open:task:add", "open:task:add");
    }

    @Test
    @DisplayName("P403-10 query 规范化：按键排序")
    void canonicalQuerySorted() {
        OpenApiSignatureService s = service();
        Map<String, String[]> qp = new LinkedHashMap<>();
        qp.put("pageSize", new String[]{"50"});
        qp.put("bbox", new String[]{"1,2,3,4"});
        qp.put("pageNum", new String[]{"1"});
        String out = s.canonicalQuery(qp);
        assertThat(out).isEqualTo("bbox=1,2,3,4&pageNum=1&pageSize=50");
    }

    @Test
    @DisplayName("P403-11 常量时间比较正确性")
    void constantTimeEqualsWorks() {
        OpenApiSignatureService s = service();
        assertThat(s.constantTimeEquals("abc", "abc")).isTrue();
        assertThat(s.constantTimeEquals("abc", "abd")).isFalse();
        assertThat(s.constantTimeEquals("abc", "abcd")).isFalse();
        assertThat(s.constantTimeEquals(null, "abc")).isFalse();
    }

    @Test
    @DisplayName("P403-12 SHA-256 与 MD5 计算结果正确")
    void hashFunctionsCorrect() {
        OpenApiSignatureService s = service();
        // sha256("abc") = ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad
        assertThat(s.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        // md5("abc") = 900150983cd24fb0d6963f7d28e17f72
        assertThat(s.md5Hex("abc")).isEqualTo("900150983cd24fb0d6963f7d28e17f72");
    }
}
