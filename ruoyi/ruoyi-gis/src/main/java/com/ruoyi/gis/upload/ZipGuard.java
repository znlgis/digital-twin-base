package com.ruoyi.gis.upload;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 解压炸弹防护（§9.4 校验链第 5 步，错误码 2013）。
 *
 * <p>依据：详细设计 §9.4 代码 9-5。ZIP 是最常见的数据包格式（SHP 必带 zip），
 * 也是解压炸弹的标准载体：一个几 KB 的 zip 可以解出几十 GB。</p>
 *
 * <h3>四项限制</h3>
 * <ul>
 *   <li>解压后总字节数 ≤ 20 GB；</li>
 *   <li>条目数 ≤ 200000；</li>
 *   <li>目录层级 ≤ 3；</li>
 *   <li>路径中不含 {@code ..}、不以 {@code /} 开头（防路径穿越）。</li>
 * </ul>
 *
 * <p><b>注意</b>：{@code ZipEntry.getSize()} 可被伪造（zip 头声明的大小与实际解压量不符），
 * 因此本类只做<b>第一道</b>拦截；真正的安全由后面的解压环节限制写出总量保证
 * （P1 阶段的解压在导入处理器内按 HARD 上限流式读取）。</p>
 *
 * @author 项目实施组
 */
@Component
public class ZipGuard {

    private static final Logger log = LoggerFactory.getLogger(ZipGuard.class);

    /** 解压后总字节上限 20GB */
    private static final long MAX_TOTAL_BYTES = 20L * 1024 * 1024 * 1024;
    /** 条目数上限 */
    private static final int MAX_ENTRIES = 200_000;
    /** 目录层级上限 */
    private static final int MAX_DEPTH = 3;

    /**
     * 校验 zip 文件。
     *
     * @param zipFile zip 路径
     * @throws GisBizException 2013 压缩包结构非法
     */
    public void check(Path zipFile) {
        long total = 0;
        int entries = 0;
        try (ZipFile zip = new ZipFile(zipFile.toFile())) {
            Enumeration<? extends ZipEntry> it = zip.entries();
            while (it.hasMoreElements()) {
                ZipEntry entry = it.nextElement();
                if (++entries > MAX_ENTRIES) {
                    throw new GisBizException(GisErrorCode.ARCHIVE_INVALID,
                            "压缩包文件数量超限（>" + MAX_ENTRIES + "）");
                }
                String name = entry.getName();
                if (name.contains("..")) {
                    throw new GisBizException(GisErrorCode.ARCHIVE_INVALID,
                            "压缩包含路径穿越片段：" + name);
                }
                if (name.startsWith("/") || name.startsWith("\\")) {
                    throw new GisBizException(GisErrorCode.ARCHIVE_INVALID,
                            "压缩包含绝对路径条目：" + name);
                }
                if (depth(name) > MAX_DEPTH) {
                    throw new GisBizException(GisErrorCode.ARCHIVE_INVALID,
                            "压缩包目录层级过深（>" + MAX_DEPTH + "）：" + name);
                }
                total += Math.max(0, entry.getSize());
                if (total > MAX_TOTAL_BYTES) {
                    throw new GisBizException(GisErrorCode.ARCHIVE_INVALID,
                            "解压后体积超限（>" + (MAX_TOTAL_BYTES / 1024 / 1024 / 1024) + "GB）");
                }
            }
        } catch (IOException e) {
            throw new GisBizException(GisErrorCode.ARCHIVE_INVALID,
                    "压缩包无法读取：" + e.getMessage(), e);
        }
        log.debug("ZipGuard 通过：{} 个条目，声明总大小 {} 字节", entries, total);
    }

    /**
     * 计算路径层级（分隔符数量）。
     *
     * @param name 条目路径
     * @return 层级
     */
    int depth(String name) {
        int d = 0;
        for (int i = 0; i < name.length(); i++) {
            if (name.charAt(i) == '/' || name.charAt(i) == '\\') {
                d++;
            }
        }
        return d;
    }
}
