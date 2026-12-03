package org.dromara.kgf.biz.domain.vo;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Date;

/**
 * 实训包。content 是教案、练习与教师指南：
 * {courseTitle, courseVersion, generatedAt, aiLabel, lessonPlans[], exercises[], teacherGuide{overview, teachingTips[], commonMistakes[], assessment}}。
 * version 是生成时的课程版本。
 */
public record KitVo(Long id, Long courseId, String courseTitle, int version, JsonNode content, long claimCount,
                    Date createTime) {
}
