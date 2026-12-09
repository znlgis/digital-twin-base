package com.ruoyi.gis.three;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * OSGB 倾斜摄影元数据解析（详细设计 §8.6）。
 *
 * <h3>为什么必须解析 metadata.xml</h3>
 * OSGB 数据包里有 {@code metadata.xml}，记录<b>数据本身的 SRS 与坐标偏移</b>。
 * §8.6 步骤 4 明确要求"读取 metadata.xml 中的 SRS 与坐标偏移，
 * 校验与任务参数是否一致"，分支 4a 规定不一致时任务失败并返回 2005，
 * 提示"以 metadata 为准重试"。
 *
 * <p>这个校验避免了最常见、代价最高的一类返工：用户填错偏移量、
 * 转换跑了几小时、产物漂移到错误位置。</p>
 *
 * <h3>典型 metadata.xml 结构</h3>
 * <pre>
 *   &lt;ModelMetadata version="1.0"&gt;
 *     &lt;SRS&gt;EPSG:4490&lt;/SRS&gt;
 *     &lt;SRSOrigin&gt;0,0,0&lt;/SRSOrigin&gt;
 *   &lt;/ModelMetadata&gt;
 * </pre>
 *
 * @author 项目实施组
 */
@Component
public class OsgbMetadataParser {

    private static final Logger log = LoggerFactory.getLogger(OsgbMetadataParser.class);

    /** 元数据文件名 */
    public static final String METADATA_FILE = "metadata.xml";

    /**
     * OSGB 元数据。
     */
    public static class OsgbMetadata {
        /** 坐标系（如 EPSG:4490 或 WKT） */
        private String srs;
        /** 原点偏移 [x, y, z] */
        private double[] srsOrigin;

        public String getSrs() { return srs; }
        public void setSrs(String srs) { this.srs = srs; }
        public double[] getSrsOrigin() { return srsOrigin; }
        public void setSrsOrigin(double[] srsOrigin) { this.srsOrigin = srsOrigin; }

        @Override
        public String toString() {
            return "OsgbMetadata{srs=" + srs + ", origin=["
                    + (srsOrigin == null ? "-" : srsOrigin[0] + "," + srsOrigin[1] + "," + srsOrigin[2])
                    + "]}";
        }
    }

    /**
     * 在解包目录中查找并解析 metadata.xml。
     *
     * <p>递归查找：OSGB 包的目录层级不固定（可能在根、可能在 Data/ 下），
     * 因此按文件名递归搜索而非硬编码路径。</p>
     *
     * @param rootDir 解包根目录
     * @return 元数据
     */
    public OsgbMetadata parse(Path rootDir) {
        Path file = findMetadata(rootDir);
        if (file == null) {
            // 分支 3a：缺少 metadata.xml
            throw new GisBizException(GisErrorCode.ARCHIVE_INVALID,
                    "OSGB 数据包缺少 metadata.xml，目录结构不合规（应为 Data/Tile_xxx/Tile_xxx.osgb + metadata.xml）");
        }
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            // 禁用外部实体，防 XXE（§9.5 输入安全）
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            DocumentBuilder b = f.newDocumentBuilder();
            Document doc = b.parse(file.toFile());

            OsgbMetadata meta = new OsgbMetadata();
            meta.setSrs(textOf(doc, "SRS"));
            String origin = textOf(doc, "SRSOrigin");
            if (origin != null && !origin.isBlank()) {
                String[] parts = origin.split(",");
                double[] o = new double[3];
                for (int i = 0; i < Math.min(3, parts.length); i++) {
                    o[i] = Double.parseDouble(parts[i].trim());
                }
                meta.setSrsOrigin(o);
            } else {
                meta.setSrsOrigin(new double[]{0, 0, 0});
            }
            log.debug("解析 OSGB 元数据：{}", meta);
            return meta;
        } catch (IOException | javax.xml.parsers.ParserConfigurationException
                 | org.xml.sax.SAXException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_PARSE_FAILED,
                    "metadata.xml 解析失败：" + e.getMessage(), e);
        } catch (NumberFormatException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_PARSE_FAILED,
                    "metadata.xml 中 SRSOrigin 不是合法数字：" + e.getMessage(), e);
        }
    }

    /**
     * 递归查找 metadata.xml。
     *
     * @param root 根目录
     * @return 路径或 null
     */
    private Path findMetadata(Path root) {
        if (root == null || !Files.isDirectory(root)) {
            return null;
        }
        try (var walk = Files.walk(root, 4)) {
            return walk.filter(p -> Files.isRegularFile(p)
                            && METADATA_FILE.equalsIgnoreCase(p.getFileName().toString()))
                    .findFirst().orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * 取标签文本（取第一个匹配）。
     *
     * @param doc 文档
     * @param tag 标签名
     * @return 文本或 null
     */
    private String textOf(Document doc, String tag) {
        NodeList list = doc.getElementsByTagName(tag);
        if (list.getLength() == 0) {
            return null;
        }
        Element el = (Element) list.item(0);
        String t = el.getTextContent();
        return t == null ? null : t.trim();
    }

    /**
     * 校验 OSGB 目录结构（§8.6 步骤 3）：Data/Tile_xxx/Tile_xxx.osgb。
     *
     * @param rootDir 解包根目录
     * @return 找到的 .osgb 文件数量
     */
    public int validateStructure(Path rootDir) {
        if (rootDir == null || !Files.isDirectory(rootDir)) {
            throw new GisBizException(GisErrorCode.ARCHIVE_INVALID, "OSGB 解包目录不存在");
        }
        List<Path> osgbFiles = new ArrayList<>();
        try (var walk = Files.walk(rootDir, 5)) {
            walk.filter(p -> Files.isRegularFile(p)
                            && p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".osgb"))
                    .forEach(osgbFiles::add);
        } catch (IOException e) {
            throw new GisBizException(GisErrorCode.ARCHIVE_INVALID,
                    "OSGB 目录扫描失败：" + e.getMessage(), e);
        }
        if (osgbFiles.isEmpty()) {
            throw new GisBizException(GisErrorCode.ARCHIVE_INVALID,
                    "未找到任何 .osgb 文件，目录结构不符合 Data/Tile_xxx/Tile_xxx.osgb");
        }
        log.debug("OSGB 目录校验通过：{} 个 .osgb 文件", osgbFiles.size());
        return osgbFiles.size();
    }
}
