package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

/** 媒体：课节语音（audio）与讲师形象（avatar；预设形象 courseId 为 0）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_media")
public class KgfMedia extends TenantEntity {

    public static final String AUDIO = "audio";
    public static final String AVATAR = "avatar";
    public static final String BGM = "bgm";

    @TableId(value = "id")
    private Long id;
    private Long courseId;
    private Long lessonId;
    private String lang;
    private String kind;
    private String objectKey;
    private String contentType;
    private Integer durationMs;
    private String subtitleJson;
    private String metaJson;
}
