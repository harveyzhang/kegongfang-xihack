package org.dromara.kgf.biz.domain.vo;

import org.dromara.kgf.biz.domain.KgfCourseAssetRef;

import java.util.Date;

public record CourseAssetRefVo(Long id, Long courseId, Long assetId, Integer assetVersion,
                               String role, String status, Date invalidatedAt) {
    public static CourseAssetRefVo from(KgfCourseAssetRef row) {
        return new CourseAssetRefVo(row.getId(), row.getCourseId(), row.getAssetId(), row.getAssetVersion(),
            row.getRole(), row.getStatus(), row.getInvalidatedAt());
    }
}
