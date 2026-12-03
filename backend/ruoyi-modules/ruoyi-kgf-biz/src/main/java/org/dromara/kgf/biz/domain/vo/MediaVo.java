package org.dromara.kgf.biz.domain.vo;

import com.fasterxml.jackson.databind.JsonNode;
import org.dromara.kgf.biz.domain.KgfMedia;
import org.dromara.kgf.biz.support.CourseJson;

/**
 * 媒体概要（不含对象存储键）。check 是语音自检结果 {bytesOk, bytesBasis, similarity, passed, asrText, resynthesized, error?, checkedAt}，
 * 还没有自检过时为 null。
 */
public record MediaVo(Long id, Long lessonId, String lang, String kind, Integer durationMs, JsonNode check) {

    public static MediaVo from(KgfMedia m) {
        JsonNode meta = CourseJson.readOrNull(m.getMetaJson());
        JsonNode check = meta == null || !meta.path("check").isObject() ? null : meta.get("check");
        return new MediaVo(m.getId(), m.getLessonId(), m.getLang(), m.getKind(), m.getDurationMs(), check);
    }
}
