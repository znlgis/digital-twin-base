package com.ruoyi.gis.service;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.domain.GisBasemap;
import com.ruoyi.gis.mapper.GisBasemapMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 底图配置服务验证（管理端与门户职责分离）。
 *
 * <p>底图此前完全硬编码，新增接口后必须保证：默认唯一、删除默认被拒、
 * 类型白名单生效 —— 否则现场换瓦片服务时可能把门户首屏搞空。</p>
 *
 * @author 项目实施组
 */
class GisBasemapServiceTest {

    private GisBasemap basemap(String name, String type, String url, String isDefault) {
        GisBasemap b = new GisBasemap();
        b.setBasemapName(name);
        b.setBasemapType(type);
        b.setUrlTemplate(url);
        b.setIsDefault(isDefault);
        return b;
    }

    private GisBasemapService serviceWith(GisBasemapMapper mapper) {
        return new GisBasemapService(mapper);
    }

    @Test
    @DisplayName("P114-1 新增默认底图：先清旧默认再插入")
    void insertDefaultClearsOldDefault() {
        GisBasemapMapper mapper = Mockito.mock(GisBasemapMapper.class);
        GisBasemapService service = serviceWith(mapper);

        service.insertBasemap(basemap("内网底图", "STYLE", "/basemap/style.json", "1"));

        verify(mapper).clearDefaultBasemap();
        verify(mapper).insertBasemap(any(GisBasemap.class));
    }

    @Test
    @DisplayName("P114-2 新增普通底图：不动默认标记")
    void insertNonDefaultKeepsDefault() {
        GisBasemapMapper mapper = Mockito.mock(GisBasemapMapper.class);
        GisBasemapService service = serviceWith(mapper);

        service.insertBasemap(basemap("备选影像", "XYZ", "/tiles/{z}/{x}/{y}.png", "0"));

        verify(mapper, never()).clearDefaultBasemap();
    }

    @Test
    @DisplayName("P114-3 类型白名单：未知类型拒绝")
    void rejectsUnknownType() {
        GisBasemapMapper mapper = Mockito.mock(GisBasemapMapper.class);
        GisBasemapService service = serviceWith(mapper);

        assertThatThrownBy(() -> service.insertBasemap(basemap("坏底图", "UNKNOWN", "/x", "0")))
                .isInstanceOf(GisBizException.class)
                .hasMessageContaining("底图类型");
    }

    @Test
    @DisplayName("P114-4 必填项：名称与地址缺失拒绝")
    void rejectsMissingFields() {
        GisBasemapService service = serviceWith(Mockito.mock(GisBasemapMapper.class));

        assertThatThrownBy(() -> service.insertBasemap(basemap("", "STYLE", "/x", "0")))
                .isInstanceOf(GisBizException.class);
        assertThatThrownBy(() -> service.insertBasemap(basemap("名", "STYLE", "", "0")))
                .isInstanceOf(GisBizException.class);
    }

    @Test
    @DisplayName("P114-5 删除默认底图必须被拒绝（否则门户首屏无底图）")
    void rejectsDeletingDefault() {
        GisBasemapMapper mapper = Mockito.mock(GisBasemapMapper.class);
        GisBasemap existing = basemap("默认", "STYLE", "/basemap/style.json", "1");
        existing.setBasemapId(1L);
        when(mapper.selectBasemapById(1L)).thenReturn(existing);

        assertThatThrownBy(() -> serviceWith(mapper).deleteBasemap(1L))
                .isInstanceOf(GisBizException.class)
                .hasMessageContaining("默认底图");
        verify(mapper, never()).deleteBasemapById(1L);
    }

    @Test
    @DisplayName("P114-6 删除不存在的底图被拒绝")
    void rejectsDeletingMissing() {
        GisBasemapMapper mapper = Mockito.mock(GisBasemapMapper.class);
        when(mapper.selectBasemapById(99L)).thenReturn(null);

        assertThatThrownBy(() -> serviceWith(mapper).deleteBasemap(99L))
                .isInstanceOf(GisBizException.class);
    }

    @Test
    @DisplayName("P114-7 查询默认底图直接透传 Mapper 结果")
    void selectDefaultPassthrough() {
        GisBasemapMapper mapper = Mockito.mock(GisBasemapMapper.class);
        GisBasemap def = basemap("默认", "STYLE", "/basemap/style.json", "1");
        when(mapper.selectDefaultBasemap()).thenReturn(def);

        assertThat(serviceWith(mapper).selectDefaultBasemap()).isSameAs(def);
        // 未 stub 的列表方法 Mockito 返回空列表（不是 null），这里只验证透传不抛异常
        assertThat(serviceWith(mapper).selectBasemapList(true)).isEmpty();
    }
}
