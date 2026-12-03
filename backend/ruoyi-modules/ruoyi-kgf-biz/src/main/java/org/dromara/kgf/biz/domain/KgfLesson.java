package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

/** 课节；每门课按 zh / en / ja 各一套，唯一键 (courseId, lang, seq)。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_lesson")
public class KgfLesson extends TenantEntity {

    @TableId(value = "id")
    private Long id;
    private Long courseId;
    private String lang;
    private Integer seq;
    private String title;
    private String script;
    private String keyPointsJson;
    private String quizJson;
}
