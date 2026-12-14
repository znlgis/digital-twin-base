package com.ruoyi.emg.library;

import com.ruoyi.emg.domain.dto.EmgIconUpsertDto;
import com.ruoyi.emg.domain.entity.EmgIcon;
import com.ruoyi.emg.domain.entity.EmgIconCatalog;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgIconImportResultVo;
import com.ruoyi.emg.domain.vo.EmgIconVo;
import com.ruoyi.emg.mapper.EmgIconCatalogMapper;
import com.ruoyi.emg.mapper.EmgIconMapper;
import com.ruoyi.emg.service.spi.EmgAssetSpiAdapter;
import com.ruoyi.gis.spi.dto.AssetUploadCmd;
import com.ruoyi.gis.spi.dto.AssetVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 图标服务测试（E501—E508）。
 *
 * <p>覆盖任务书要求的「图标引用保护 6022」「SVG 内容安全 6107」「PNG 走 SPI-05 且失败 6032」
 * 与分类树构建；上传与导入共用同一条校验链，这里对两者各断言一次。</p>
 *
 * @author 项目实施组
 */
class EmgIconServiceImplTest {

    private static final Long USER_ID = 10086L;
    private static final Long ICON_ID = 51L;
    private static final Long CATEGORY_ID = 7L;

    private final EmgIconMapper iconMapper = mock(EmgIconMapper.class);
    private final EmgIconCatalogMapper catalogMapper = mock(EmgIconCatalogMapper.class);
    private final EmgAssetSpiAdapter assetSpiAdapter = mock(EmgAssetSpiAdapter.class);
    private final EmgIconContentGuard contentGuard = new EmgIconContentGuard(524288L);
    private final EmgIconServiceImpl service = new EmgIconServiceImpl(iconMapper, catalogMapper,
            contentGuard, assetSpiAdapter);

    {
        when(catalogMapper.selectById(CATEGORY_ID)).thenReturn(catalog("EMG_FIRE", "消防"));
        when(catalogMapper.selectByCode("EMG_FIRE")).thenReturn(catalog("EMG_FIRE", "消防"));
        when(catalogMapper.selectEnabled()).thenReturn(List.of(catalog("EMG_FIRE", "消防")));
        when(iconMapper.countSameName(anyLong(), anyString(), any())).thenReturn(0L);
        when(iconMapper.selectByCode(anyString())).thenReturn(null);
    }

    @Test
    @DisplayName("E505：被图形引用的图标不可删除，返回 6022")
    void delete_rejects_referenced_icon() {
        when(iconMapper.selectById(ICON_ID)).thenReturn(icon("SYSTEM", USER_ID));
        when(iconMapper.countReferencedByPlot(ICON_ID)).thenReturn(3L);

        assertThatThrownBy(() -> service.delete(ICON_ID, USER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.ICON_REFERENCED.getCode());
        verify(iconMapper, never()).markDeleted(anyLong());
    }

    @Test
    @DisplayName("E505：未被引用的图标逻辑删除")
    void delete_marks_unreferenced_icon() {
        when(iconMapper.selectById(ICON_ID)).thenReturn(icon("SYSTEM", USER_ID));
        when(iconMapper.countReferencedByPlot(ICON_ID)).thenReturn(0L);

        assertThat(service.delete(ICON_ID, USER_ID).deleted()).isTrue();
        verify(iconMapper).markDeleted(ICON_ID);
    }

    @Test
    @DisplayName("E503：SVG 含 script 返回 6107")
    void upload_rejects_unsafe_svg() {
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"
                .getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> service.upload("危险图标", "EMG_DANGER", CATEGORY_ID, null, svg,
                "image/svg+xml", USER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_CONTENT_UNSAFE.getCode());
        verify(iconMapper, never()).insert(any());
    }

    @Test
    @DisplayName("E503：SVG 含 onload 事件属性同样返回 6107")
    void upload_rejects_svg_event_handler() {
        byte[] svg = "<svg onload=\"alert(1)\"></svg>".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> service.upload("危险图标", "EMG_DANGER", CATEGORY_ID, null, svg,
                "image/svg+xml", USER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_CONTENT_UNSAFE.getCode());
    }

    @Test
    @DisplayName("E503：合法 SVG 落库并返回视图")
    void upload_stores_svg() {
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><rect width=\"8\" height=\"8\"/></svg>"
                .getBytes(StandardCharsets.UTF_8);
        when(iconMapper.insert(any(EmgIcon.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, EmgIcon.class).setIconId(ICON_ID);
            return 1;
        });
        EmgIcon stored = icon("SYSTEM", USER_ID);
        stored.setSvgText(new String(svg, StandardCharsets.UTF_8));
        stored.setMimeType("image/svg+xml");
        when(iconMapper.selectById(ICON_ID)).thenReturn(stored);

        EmgIconVo vo = service.upload("消防车", "EMG_FIRE_TRUCK", CATEGORY_ID, "车,消防", svg,
                "image/svg+xml", USER_ID);
        assertThat(vo.iconId()).isEqualTo(ICON_ID);
        assertThat(vo.categoryCode()).isEqualTo("EMG_FIRE");
        ArgumentCaptor<EmgIcon> captor = ArgumentCaptor.forClass(EmgIcon.class);
        verify(iconMapper).insert(captor.capture());
        assertThat(captor.getValue().getSvgText()).contains("<svg");
    }

    @Test
    @DisplayName("E503：PNG 经 SPI-05 上传并保存 asset_id，不写二进制")
    void upload_png_goes_through_asset_spi() {
        byte[] png = png(32, 32);
        when(assetSpiAdapter.upload(any(AssetUploadCmd.class)))
                .thenReturn(new AssetVO(9001L, "icon.png", 68L, "/asset/9001", "image/png"));
        when(iconMapper.insert(any(EmgIcon.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, EmgIcon.class).setIconId(ICON_ID);
            return 1;
        });
        EmgIcon stored = icon("SYSTEM", USER_ID);
        stored.setAssetId("9001");
        stored.setMimeType("image/png");
        stored.setWidth(32);
        stored.setHeight(32);
        when(iconMapper.selectById(ICON_ID)).thenReturn(stored);

        EmgIconVo vo = service.upload("消防车位图", "EMG_FIRE_PNG", CATEGORY_ID, null, png,
                "image/png", USER_ID);
        assertThat(vo.assetId()).isEqualTo("9001");
        ArgumentCaptor<EmgIcon> captor = ArgumentCaptor.forClass(EmgIcon.class);
        verify(iconMapper).insert(captor.capture());
        assertThat(captor.getValue().getAssetId()).isEqualTo("9001");
        assertThat(captor.getValue().getSvgText()).isNull();
    }

    @Test
    @DisplayName("E503：位图上传失败返回 6032 且不写库")
    void upload_png_failure_returns_6032_without_persist() {
        when(assetSpiAdapter.upload(any(AssetUploadCmd.class))).thenReturn(null);
        assertThatThrownBy(() -> service.upload("消防车位图", "EMG_FIRE_PNG", CATEGORY_ID, null,
                png(32, 32), "image/png", USER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.PLATFORM_UNAVAILABLE.getCode());
        verify(iconMapper, never()).insert(any());
    }

    @Test
    @DisplayName("E503：PNG 超过 512×512 返回 6106")
    void upload_rejects_large_png() {
        assertThatThrownBy(() -> service.upload("大图", "EMG_BIG", CATEGORY_ID, null, png(1024, 32),
                "image/png", USER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_FILE_INVALID.getCode());
    }

    @Test
    @DisplayName("E507：批量导入逐条校验并返回失败明细")
    void import_partial_success() {
        when(iconMapper.insert(any(EmgIcon.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, EmgIcon.class).setIconId(ICON_ID);
            return 1;
        });
        EmgIcon stored = icon("SYSTEM", USER_ID);
        when(iconMapper.selectById(ICON_ID)).thenReturn(stored);

        EmgIconImportResultVo result = service.importIcons(new com.ruoyi.emg.domain.dto.EmgIconImportDto(
                List.of(
                        new com.ruoyi.emg.domain.dto.EmgIconImportDto.EmgIconImportItem("消防车", "EMG_A1",
                                "EMG_FIRE", "<svg></svg>", null, null),
                        new com.ruoyi.emg.domain.dto.EmgIconImportDto.EmgIconImportItem("坏图标", "EMG_A2",
                                "EMG_FIRE", "<svg><script>x</script></svg>", null, null),
                        new com.ruoyi.emg.domain.dto.EmgIconImportDto.EmgIconImportItem("未知分类", "EMG_A3",
                                "NOPE", "<svg></svg>", null, null))), USER_ID);
        assertThat(result.successCount()).isEqualTo(1);
        assertThat(result.failureCount()).isEqualTo(2);
        assertThat(result.failures()).extracting(EmgIconImportResultVo.EmgIconImportFailureVo::index)
                .containsExactly(1, 2);
    }

    @Test
    @DisplayName("E501：分类树按 parent_id 组树并隐藏他人个人分类")
    void catalog_tree_hides_personal_categories() {
        EmgIconCatalog root = catalog("EMG_FIRE", "消防");
        EmgIconCatalog child = catalog("EMG_FIRE_VEHICLE", "消防车辆");
        child.setCategoryId(8L);
        child.setParentId(CATEGORY_ID);
        EmgIconCatalog otherPersonal = catalog("EMG_MINE", "他人个性分类");
        otherPersonal.setCategoryId(9L);
        otherPersonal.setScope("PERSONAL");
        otherPersonal.setOwnerId(999L);
        when(catalogMapper.selectEnabled()).thenReturn(List.of(root, child, otherPersonal));

        var tree = service.catalogTree(USER_ID);
        assertThat(tree).hasSize(1);
        assertThat(tree.get(0).categoryCode()).isEqualTo("EMG_FIRE");
        assertThat(tree.get(0).children()).extracting("categoryCode")
                .containsExactly("EMG_FIRE_VEHICLE");
    }

    @Test
    @DisplayName("E504：个人图标非属主不可维护，返回 6008")
    void update_rejects_other_personal_icon() {
        EmgIcon other = icon("PERSONAL", 999L);
        when(iconMapper.selectById(ICON_ID)).thenReturn(other);
        assertThatThrownBy(() -> service.update(ICON_ID,
                new EmgIconUpsertDto("新名字", null, null, null, null, null, null), USER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.PERMISSION_DENIED.getCode());
    }

    /**
     * 构造分类。
     *
     * @param code 编码
     * @param name 名称
     * @return 分类
     */
    private EmgIconCatalog catalog(String code, String name) {
        EmgIconCatalog catalog = new EmgIconCatalog();
        catalog.setCategoryId(CATEGORY_ID);
        catalog.setCategoryCode(code);
        catalog.setCategoryName(name);
        catalog.setSortNo(10);
        catalog.setScope("SYSTEM");
        catalog.setStatus("ON");
        return catalog;
    }

    /**
     * 构造图标。
     *
     * @param scope   作用域
     * @param ownerId 属主
     * @return 图标
     */
    private EmgIcon icon(String scope, Long ownerId) {
        EmgIcon icon = new EmgIcon();
        icon.setIconId(ICON_ID);
        icon.setCategoryId(CATEGORY_ID);
        icon.setIconName("消防车");
        icon.setIconCode("EMG_FIRE_TRUCK");
        icon.setScope(scope);
        icon.setOwnerId(ownerId);
        icon.setStatus("ON");
        icon.setWidth(32);
        icon.setHeight(32);
        icon.setDeleted(Boolean.FALSE);
        return icon;
    }

    /**
     * 构造最小合法 PNG（含 IHDR 宽高）。
     *
     * @param width  宽
     * @param height 高
     * @return PNG 字节
     */
    private byte[] png(int width, int height) {
        byte[] bytes = new byte[64];
        byte[] magic = new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        System.arraycopy(magic, 0, bytes, 0, magic.length);
        // 长度(4)+类型(4)+宽(4)+高(4)
        bytes[8] = 0;
        bytes[9] = 0;
        bytes[10] = 0;
        bytes[11] = 13;
        bytes[12] = 'I';
        bytes[13] = 'H';
        bytes[14] = 'D';
        bytes[15] = 'R';
        bytes[16] = (byte) (width >>> 24);
        bytes[17] = (byte) (width >>> 16);
        bytes[18] = (byte) (width >>> 8);
        bytes[19] = (byte) width;
        bytes[20] = (byte) (height >>> 24);
        bytes[21] = (byte) (height >>> 16);
        bytes[22] = (byte) (height >>> 8);
        bytes[23] = (byte) height;
        return bytes;
    }
}
