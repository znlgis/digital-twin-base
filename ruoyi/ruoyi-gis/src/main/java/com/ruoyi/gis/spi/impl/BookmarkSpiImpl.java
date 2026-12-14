package com.ruoyi.gis.spi.impl;

import com.ruoyi.gis.domain.GisBookmark;
import com.ruoyi.gis.service.GisBookmarkService;
import com.ruoyi.gis.spi.IBookmarkSpi;
import com.ruoyi.gis.spi.dto.BookmarkCmd;
import com.ruoyi.gis.spi.dto.BookmarkVO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * SPI-06 视图快照契约实现。
 *
 * <p>委托 {@link GisBookmarkService}，与 REST 书签接口共用同一存储与权限口径。</p>
 *
 * @author 项目实施组
 */
@Service
public class BookmarkSpiImpl implements IBookmarkSpi {

    private final GisBookmarkService bookmarkService;

    public BookmarkSpiImpl(GisBookmarkService bookmarkService) {
        this.bookmarkService = bookmarkService;
    }

    @Override
    public BookmarkVO save(BookmarkCmd cmd) {
        GisBookmark bookmark = new GisBookmark();
        bookmark.setBookmarkName(cmd.getBookmarkName());
        bookmark.setViewState(cmd.getViewJson());
        bookmark.setThumbnailPath(cmd.getThumbnail());
        Long id = SpiExceptionMapper.call(() ->
                bookmarkService.insert(bookmark, cmd.getOwnerId(), null, "spi"));
        return new BookmarkVO(id, cmd.getBookmarkName(), cmd.getViewJson(), cmd.getThumbnail(), cmd.getOwnerId());
    }

    @Override
    public BookmarkVO restore(Long bookmarkId) {
        GisBookmark b = SpiExceptionMapper.call(() -> bookmarkService.getById(bookmarkId, null));
        if (b == null) {
            return null;
        }
        return toVO(b);
    }

    @Override
    public List<BookmarkVO> list(Long ownerId) {
        Map<String, Object> page = SpiExceptionMapper.call(
                () -> bookmarkService.page(ownerId, null, 1, 200));
        Object rows = page == null ? null : page.get("rows");
        List<BookmarkVO> out = new ArrayList<>();
        if (rows instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof GisBookmark b) {
                    out.add(toVO(b));
                }
            }
        }
        return out.isEmpty() ? Collections.emptyList() : out;
    }

    /**
     * 实体 → 契约视图。
     *
     * @param b 书签实体
     * @return 契约视图
     */
    private BookmarkVO toVO(GisBookmark b) {
        return new BookmarkVO(b.getBookmarkId(), b.getBookmarkName(), b.getViewState(),
                b.getThumbnailPath(), b.getOwnerId());
    }
}