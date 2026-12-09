package com.ruoyi.gis.spatial.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 几何质量校验结果。
 *
 * @author 项目实施组
 */
public class ValidationResult {

    /** 是否通过校验（无阻断级问题） */
    private boolean valid = true;

    /** 问题列表 */
    private List<Issue> issues = new ArrayList<>();

    /** 自动修复的要素数 */
    private int repairedCount;

    /**
     * 通过校验的构造。
     *
     * @return 校验结果
     */
    public static ValidationResult pass() {
        return new ValidationResult();
    }

    /**
     * 追加问题；存在阻断级问题时整体判定为不通过。
     *
     * @param issue 问题条目
     * @return 当前对象
     */
    public ValidationResult addIssue(Issue issue) {
        if (issues == null) {
            issues = new ArrayList<>();
        }
        issues.add(issue);
        if (issue.getSeverity() != null && issue.getSeverity().isBlocking()) {
            valid = false;
        }
        return this;
    }

    /**
     * 是否存在阻断级问题。
     *
     * @return true 表示阻断入库
     */
    public boolean hasBlocking() {
        return issues != null && issues.stream()
                .anyMatch(i -> i.getSeverity() != null && i.getSeverity().isBlocking());
    }

    public boolean isValid() {
        return valid;
    }

    public void setValid(boolean valid) {
        this.valid = valid;
    }

    public List<Issue> getIssues() {
        return issues;
    }

    public void setIssues(List<Issue> issues) {
        this.issues = issues == null ? new ArrayList<>() : issues;
    }

    public int getRepairedCount() {
        return repairedCount;
    }

    public void setRepairedCount(int repairedCount) {
        this.repairedCount = repairedCount;
    }

    @Override
    public String toString() {
        return "ValidationResult{valid=" + valid + ", issues=" + issues.size() + '}';
    }
}
