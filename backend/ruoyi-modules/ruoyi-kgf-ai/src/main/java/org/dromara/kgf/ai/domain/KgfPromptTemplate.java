package org.dromara.kgf.ai.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_prompt_template")
public class KgfPromptTemplate extends BaseEntity {

    @TableId(value = "id")
    private Long id;
    private String tplKey;
    private Integer tplVersion;
    private String content;
    private String active;
    private String remark;
}
