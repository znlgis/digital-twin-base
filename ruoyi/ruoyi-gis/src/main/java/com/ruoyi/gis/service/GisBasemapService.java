package com.ruoyi.gis.service;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisBasemap;
import com.ruoyi.gis.mapper.GisBasemapMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 底图服务。
 *
 * <p>底图此前只在部署侧 style.json 里硬编码，管理端改不了。这里让「默认底图 / 备选底图」
 * 成为可管理数据，门户读默认底图决定首屏样式。</p>
 *
 * @author 项目实施组
 */
@Service
public class GisBasemapService {

    private final GisBasemapMapper basemapMapper;

    public GisBasemapService(GisBasemapMapper basemapMapper) {
        this.basemapMapper = basemapMapper;
    }

    /**
     * 查询底图列表。
     *
     * @param onlyEnabled 是否只返回启用项（门户传 true，管理端传 false）
     * @return 底图列表
     */
    @DataSource(DataSourceType.SLAVE)
    public List<GisBasemap> selectBasemapList(boolean onlyEnabled) {
        return basemapMapper.selectBasemapList(onlyEnabled);
    }

    /**
     * 查询默认底图（门户首屏用）。
     *
     * @return 默认底图；没有配置时返回 null（门户回退到部署侧 style.json）
     */
    @DataSource(DataSourceType.SLAVE)
    public GisBasemap selectDefaultBasemap() {
        return basemapMapper.selectDefaultBasemap();
    }

    /**
     * 新增底图。
     *
     * @param basemap 底图
     * @return 底图 ID
     */
    @DataSource(DataSourceType.SLAVE)
    @Transactional(rollbackFor = Exception.class)
    public Long insertBasemap(GisBasemap basemap) {
        validate(basemap);
        if ("1".equals(basemap.getIsDefault())) {
            // 默认底图全局唯一：先清掉旧默认，再插入新的
            basemapMapper.clearDefaultBasemap();
        }
        basemapMapper.insertBasemap(basemap);
        return basemap.getBasemapId();
    }

    /**
     * 修改底图。
     *
     * @param basemap 底图
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    @Transactional(rollbackFor = Exception.class)
    public int updateBasemap(GisBasemap basemap) {
        if (basemap.getBasemapId() == null) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "basemapId 不能为空");
        }
        validate(basemap);
        if ("1".equals(basemap.getIsDefault())) {
            basemapMapper.clearDefaultBasemap();
        }
        return basemapMapper.updateBasemap(basemap);
    }

    /**
     * 逻辑删除底图。
     *
     * <p>默认底图不允许删除：删掉之后门户首屏没有底图可用，必须先指定新的默认底图。</p>
     *
     * @param basemapId 底图 ID
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    @Transactional(rollbackFor = Exception.class)
    public int deleteBasemap(Long basemapId) {
        GisBasemap existing = basemapMapper.selectBasemapById(basemapId);
        if (existing == null) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "底图不存在或已删除");
        }
        if ("1".equals(existing.getIsDefault())) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING,
                    "不能删除默认底图，请先把其它底图设为默认");
        }
        return basemapMapper.deleteBasemapById(basemapId);
    }

    /**
     * 校验必填项与类型。
     *
     * @param basemap 底图
     */
    private void validate(GisBasemap basemap) {
        if (basemap.getBasemapName() == null || basemap.getBasemapName().isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "底图名称不能为空");
        }
        if (basemap.getUrlTemplate() == null || basemap.getUrlTemplate().isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "底图地址不能为空");
        }
        String type = basemap.getBasemapType();
        if (type == null || type.isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "底图类型不能为空");
        }
        // 白名单：防止前端传任意类型，到门户侧无法渲染
        if (!java.util.Set.of("STYLE", "XYZ", "WMTS", "WMS", "TILES3D", "TERRAIN").contains(type)) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING,
                    "底图类型必须是 STYLE/XYZ/WMTS/WMS/TILES3D/TERRAIN 之一：" + type);
        }
    }
}
