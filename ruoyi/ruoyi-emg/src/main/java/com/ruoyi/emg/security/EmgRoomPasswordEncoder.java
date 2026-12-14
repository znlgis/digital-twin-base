package com.ruoyi.emg.security;

import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.Base64;

/**
 * 房间口令哈希器（PBKDF2-HMAC-SHA256 + 随机盐）。
 *
 * <p>依据：详设 V1.0 §5.3「口令只存哈希与盐，不存明文」与 §9.2 房间口令；配置项
 * {@code emg.room.password-iterations} 默认 120000（§2.7 表 2-7）。</p>
 *
 * <h3>为什么不用平台用户的 BCrypt</h3>
 * 平台的 {@code SecurityUtils.encryptPassword} 走的是 BCrypt，房间口令与用户口令是两类凭证：
 * 房间口令会被房主在群里口头传播，强度远低于账号口令，需要更重的迭代成本；
 * 并且机房口令不能复用平台账号口令的加密策略，否则一次策略升级会同时影响两套凭证。
 * PBKDF2 是 JDK 自带算法，业务模块不必引入新依赖（依赖收敛约束）。</p>
 *
 * <h3>为什么把盐与迭代次数一起存进 salt 字段</h3>
 * 表里只有一个是非两分的 salt 字段（varchar(32)）。若盐单独存，
 * 将来调高迭代次数时旧口令全部失效；把「迭代次数$盐」编码进同一列后，
 * 校验时按记录里的次数计算，存量口令可在下次登录成功时静默升级（§14.3 安全类配置）。
 * 32 字符预算：迭代次数（6 位）+ 分隔符（1）+ Base64 16 字节盐（24 位）= 31 位，刚好放得下。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgRoomPasswordEncoder {

    /** PBKDF2 算法名 */
    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";

    /** 派生密钥长度（位） */
    private static final int KEY_LENGTH_BITS = 256;

    /** 盐字节数：16 字节 → Base64 24 字符 */
    private static final int SALT_BYTES = 16;

    /** 迭代次数与盐的分隔符 */
    private static final String SEPARATOR = "$";

    /** 本次部署的哈希迭代次数 */
    private final int iterations;

    /** 密码学安全随机源；SecureRandom 本身线程安全 */
    private final SecureRandom random = new SecureRandom();

    /**
     * 构造哈希器。
     *
     * @param iterations 迭代次数，来自 {@code emg.room.password-iterations}，缺省 120000
     * @throws IllegalArgumentException 迭代次数小于 1000 时抛出（防配置误写成 1 导致口令形同明文）
     */
    public EmgRoomPasswordEncoder(@Value("${emg.room.password-iterations:120000}") int iterations) {
        if (iterations < 1000) {
            throw new IllegalArgumentException("emg.room.password-iterations 不得小于 1000，当前=" + iterations);
        }
        this.iterations = iterations;
    }

    /**
     * 给明文口令计算哈希。
     *
     * <p>返回的两段分别落库：{@code hash} 进 password_hash，{@code salt} 进 password_salt。
     * 盐里带迭代次数，是为了将来调参时能逐步升级存量口令。</p>
     *
     * @param rawPassword 明文口令，不能为空
     * @return 哈希与盐的组合
     * @throws EmgBizException           无法计算哈希时抛 6032（属于平台能力不可用）
     * @throws IllegalArgumentException 口令为空时抛出
     */
    public PasswordHash encode(String rawPassword) {
        if (rawPassword == null || rawPassword.isEmpty()) {
            throw new IllegalArgumentException("口令不能为空");
        }
        byte[] salt = new byte[SALT_BYTES];
        random.nextBytes(salt);
        String hash = derive(rawPassword, salt, iterations);
        String saltText = iterations + SEPARATOR + Base64.getEncoder().encodeToString(salt);
        return new PasswordHash(hash, saltText);
    }

    /**
     * 校验明文口令是否匹配已存哈希。
     *
     * <p>用 {@link MessageDigest#isEqual} 做定长比较，避免逐字节短路带来的时序差异。</p>
     *
     * @param rawPassword 明文口令，为空视为不匹配
     * @param hash        已存哈希，为空视为不匹配
     * @param salt        已存盐（含迭代次数），格式非法视为不匹配
     * @return 匹配返回 true；任何参数缺失或格式异常都返回 false，不抛异常
     */
    public boolean matches(String rawPassword, String hash, String salt) {
        if (rawPassword == null || rawPassword.isEmpty() || hash == null || salt == null) {
            return false;
        }
        int sep = salt.indexOf(SEPARATOR);
        if (sep <= 0 || sep >= salt.length() - 1) {
            return false;
        }
        int storedIterations;
        try {
            storedIterations = Integer.parseInt(salt.substring(0, sep));
        } catch (NumberFormatException e) {
            return false;
        }
        byte[] saltBytes = Base64.getDecoder().decode(salt.substring(sep + 1));
        String actual = derive(rawPassword, saltBytes, storedIterations);
        return MessageDigest.isEqual(actual.getBytes(StandardCharsets.UTF_8), hash.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 判断已存盐的迭代次数是否低于当前配置，用于口令静默升级。
     *
     * @param salt 已存盐
     * @return 需要升级返回 true；salt 为空或格式非法也返回 true（下次成功校验后重算）
     */
    public boolean needsUpgrade(String salt) {
        if (salt == null) {
            return true;
        }
        int sep = salt.indexOf(SEPARATOR);
        if (sep <= 0) {
            return true;
        }
        try {
            return Integer.parseInt(salt.substring(0, sep)) < iterations;
        } catch (NumberFormatException e) {
            return true;
        }
    }

    /**
     * 当前配置的迭代次数（供测试与审计断言使用）。
     *
     * @return 迭代次数
     */
    public int getIterations() {
        return iterations;
    }

    /**
     * 按 PBKDF2 派生 Base64 哈希。
     *
     * @param rawPassword 明文口令
     * @param salt        盐
     * @param rounds      迭代次数
     * @return Base64 哈希
     */
    private String derive(String rawPassword, byte[] salt, int rounds) {
        PBEKeySpec spec = new PBEKeySpec(rawPassword.toCharArray(), salt, rounds, KEY_LENGTH_BITS);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance(ALGORITHM);
            return Base64.getEncoder().encodeToString(factory.generateSecret(spec).getEncoded());
        } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
            throw new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE, "房间口令哈希计算失败", e);
        } finally {
            spec.clearPassword();
        }
    }

    /**
     * 哈希与盐的组合。
     *
     * @param hash 口令哈希（Base64）
     * @param salt 盐（迭代次数$Base64 盐）
     */
    public record PasswordHash(String hash, String salt) {
    }
}
