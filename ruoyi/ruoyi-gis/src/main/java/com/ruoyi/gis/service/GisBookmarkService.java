package com.ruoyi.gis.service;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisBookmark;
import com.ruoyi.gis.mapper.GisBookmarkMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 书签服务（API-601 ~ API-605）。
 *
 * <p>依据：详细设计 §6.10。书签保存视图状态 JSON，
 * 与地图工程文件结构兼容，便于后续以工程文件形式加载。</p>
 *
 * <h3>数据权限</h3>
 * scope_type 0 私有 / 1 部门 / 2 公开。列表按可见性过滤（SQL 层完成，前端不裁剪）；
 * 删除只能删自己的（owner_id 匹配），否则影响 0 行并提示越权（3004）。
 *
 * @author 项目实施组
 */
@Service
public class GisBookmarkService {

    private final GisBookmarkMapper bookmarkMapper;

    public GisBookmarkService(GisBookmarkMapper bookmarkMapper) {
        this.bookmarkMapper = bookmarkMapper;
    }

    /**
     * 分页查询书签（API-601）。
     *
     * @param userId   当前用户 ID
     * @param deptId   当前部门 ID
     * @param pageNum  页码
     * @param pageSize 每页条数
     * @return 分页结果
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> page(Long userId, Long deptId, int pageNum, int pageSize) {
        if (pageSize > 200) {
            throw new GisBizException(GisErrorCode.PAGE_INVALID, "pageSize 上限为 200");
        }
        int pn = Math.max(1, pageNum);
        int ps = Math.max(1, pageSize);
        List<GisBookmark> rows = bookmarkMapper.selectBookmarkPage(userId, deptId, (pn - 1) * ps, ps);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rows", rows);
        result.put("total", bookmarkMapper.countBookmark(userId, deptId));
        result.put("pageNum", pn);
        result.put("pageSize", ps);
        return result;
    }

    /**
     * 查询书签详情（API-602）。
     *
     * @param bookmarkId 书签 ID
     * @param userId     当前用户 ID
     * @return 书签
     */
    @DataSource(DataSourceType.SLAVE)
    public GisBookmark getById(Long bookmarkId, Long userId) {
        GisBookmark b = bookmarkMapper.selectBookmarkById(bookmarkId);
        if (b == null) {
            throw new GisBizException(GisErrorCode.RESOURCE_FORBIDDEN, "书签不存在或已删除");
        }
        // 私有书签仅 owner 可见（3004 越权访问）
        if ("0".equals(b.getScopeType()) && !java.util.Objects.equals(b.getOwnerId(), userId)) {
            throw new GisBizException(GisErrorCode.RESOURCE_FORBIDDEN, "无权访问该资源");
        }
        return b;
    }

    /**
     * 新增书签（API-603）。
     *
     * @param bookmark 书签
     * @param userId   所有者
     * @param deptId   部门
     * @param createBy 创建人
     * @return 书签 ID
     */
    @DataSource(DataSourceType.SLAVE)
    @Transactional(rollbackFor = Exception.class)
    public Long insert(GisBookmark bookmark, Long userId, Long deptId, String createBy) {
        if (bookmark.getBookmarkName() == null || bookmark.getBookmarkName().isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "书签名称不能为空");
        }
        if (bookmark.getViewState() == null || bookmark.getViewState().isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "视图状态不能为空");
        }
        bookmark.setOwnerId(userId);
        bookmark.setDeptId(deptId);
        bookmark.setCreateBy(createBy);
        if (bookmark.getScopeType() == null) {
            bookmark.setScopeType("0");
        }
        bookmarkMapper.insertBookmark(bookmark);
        return bookmark.getBookmarkId();
    }

    /**
     * 修改书签（API-604）。
     *
     * @param bookmark 书签
     * @param userId   当前用户（只能改自己的）
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    public int update(GisBookmark bookmark, Long userId) {
        if (bookmark.getBookmarkId() == null) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "bookmarkId 不能为空");
        }
        GisBookmark existing = bookmarkMapper.selectBookmarkById(bookmark.getBookmarkId());
        if (existing == null) {
            throw new GisBizException(GisErrorCode.RESOURCE_FORBIDDEN, "书签不存在或已删除");
        }
        if (!java.util.Objects.equals(existing.getOwnerId(), userId)) {
            throw new GisBizException(GisErrorCode.RESOURCE_FORBIDDEN, "无权修改他人书签");
        }
        return bookmarkMapper.updateBookmark(bookmark);
    }

    /**
     * 删除书签（API-605）。
     *
     * @param bookmarkId 书签 ID
     * @param userId     当前用户（只能删自己的）
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    public int delete(Long bookmarkId, Long userId) {
        int n = bookmarkMapper.deleteBookmark(bookmarkId, userId);
        if (n == 0) {
            throw new GisBizException(GisErrorCode.RESOURCE_FORBIDDEN, "无权删除该资源或书签不存在");
        }
        return n;
    }
}
