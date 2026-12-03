package org.dromara.kgf.biz.domain.vo;

import org.dromara.kgf.biz.domain.KgfCourse;

import java.util.Date;

/** 课程列表项；flagged 对外是布尔值（库里是 '0' / '1'）。 */
public record CourseListVo(Long id, String title, String summary, String status, String step, boolean flagged,
                           Integer version, Date publishedAt, Date createTime) {

    public static CourseListVo from(KgfCourse c) {
        return new CourseListVo(c.getId(), nz(c.getTitle()), nz(c.getSummary()), c.getStatus(), nz(c.getStep()),
            "1".equals(c.getFlagged()), c.getVersion(), c.getPublishedAt(), c.getCreateTime());
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
