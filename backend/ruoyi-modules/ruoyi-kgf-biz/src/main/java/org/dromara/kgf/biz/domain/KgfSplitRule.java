package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

/** 分润规则：按租户一套，版本递增，只有一个生效版本。四项百分比合计必须为 100。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_split_rule")
public class KgfSplitRule extends TenantEntity {

    @TableId(value = "id")
    private Long id;
    private Integer version;
    private Integer creatorPct;
    private Integer platformPct;
    private Integer outletPct;
    private Integer promoterPct;
    /** '1' 生效，'0' 历史。 */
    private String active;
}
