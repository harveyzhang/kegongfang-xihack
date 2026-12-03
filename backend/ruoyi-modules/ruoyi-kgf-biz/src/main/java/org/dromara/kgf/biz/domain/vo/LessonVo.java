package org.dromara.kgf.biz.domain.vo;

import com.fasterxml.jackson.databind.JsonNode;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.dromara.kgf.biz.support.CourseJson;

/** 课节；keyPoints 为 [{text,anchors}]，quiz 为 [{question,options,answer,anchors}]（与编辑接口提交的形状一致）。 */
public record LessonVo(Long id, Integer seq, String title, String script, JsonNode keyPoints, JsonNode quiz) {

    public static LessonVo from(KgfLesson l) {
        return new LessonVo(l.getId(), l.getSeq(), l.getTitle(), l.getScript() == null ? "" : l.getScript(),
            CourseJson.readArray(l.getKeyPointsJson()), CourseJson.readArray(l.getQuizJson()));
    }
}
