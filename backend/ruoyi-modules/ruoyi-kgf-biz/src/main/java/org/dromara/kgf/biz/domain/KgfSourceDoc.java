package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

/** 资料原文：规整后的全文与段数、SHA-256。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_source_doc")
public class KgfSourceDoc extends TenantEntity {

    @TableId(value = "id")
    private Long id;
    private String title;
    private String fileName;
    private String fullText;
    private Integer paraCount;
    private String sha256;
}
