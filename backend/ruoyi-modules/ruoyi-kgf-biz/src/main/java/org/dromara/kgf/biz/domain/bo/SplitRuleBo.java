package org.dromara.kgf.biz.domain.bo;

import lombok.Data;

/** 分润规则：四项整数百分比，合计必须为 100。 */
@Data
public class SplitRuleBo {

    private Integer creatorPct;
    private Integer platformPct;
    private Integer outletPct;
    private Integer promoterPct;
}
