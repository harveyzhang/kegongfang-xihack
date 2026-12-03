package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

/** 实训包：每门课每个课程版本一份。content_json 是 JSON 文本：教案、练习、教师指南。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_training_kit")
public class KgfTrainingKit extends TenantEntity {

    @TableId(value = "id")
    private Long id;
    private Long courseId;
    /** 生成时的课程版本。 */
    private Integer version;
    private String contentJson;
}
