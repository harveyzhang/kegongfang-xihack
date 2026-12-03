package org.dromara.kgf.biz.domain.bo;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.Data;

/** 审核编辑：{lessons:[{seq,title,script,keyPoints,quiz}], avatarMediaId?, voiceId?}，只改中文。 */
@Data
public class UpdateLessonsBo {

    /** 课节数组；结构由 CourseJson.validateLessons 校验，所以这里不做类型约束。 */
    private JsonNode lessons;

    /** 讲师形象（kgf_media 里的预设形象）；不传表示不改。 */
    private Long avatarMediaId;

    /** 声音档案 ID；必须与所选讲师形象性别一致。 */
    private String voiceId;
}
