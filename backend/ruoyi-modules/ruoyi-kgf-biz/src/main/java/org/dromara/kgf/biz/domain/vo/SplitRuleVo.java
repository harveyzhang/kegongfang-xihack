package org.dromara.kgf.biz.domain.vo;

import org.dromara.kgf.biz.domain.KgfSplitRule;

/** 当前生效的分润规则。 */
public record SplitRuleVo(int version, int creatorPct, int platformPct, int outletPct, int promoterPct) {

    public static SplitRuleVo from(KgfSplitRule r) {
        return new SplitRuleVo(r.getVersion(), r.getCreatorPct(), r.getPlatformPct(), r.getOutletPct(), r.getPromoterPct());
    }
}
