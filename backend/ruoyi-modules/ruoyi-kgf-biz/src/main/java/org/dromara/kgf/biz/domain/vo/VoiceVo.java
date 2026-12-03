package org.dromara.kgf.biz.domain.vo;

/** 讲师声音：gender 为 female / male；source/type 只描述目录来源，不包含凭据。 */
public record VoiceVo(String id, String label, String gender, String source, String type) {

    public VoiceVo(String id, String label, String gender) {
        this(id, label, gender, "preset", "preset");
    }
}
