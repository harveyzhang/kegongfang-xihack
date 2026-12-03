package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.biz.domain.KgfSplitRule;
import org.dromara.kgf.biz.domain.bo.SplitRuleBo;
import org.dromara.kgf.biz.domain.vo.SplitRuleVo;
import org.dromara.kgf.biz.domain.vo.VersionVo;
import org.dromara.kgf.biz.mapper.KgfSplitRuleMapper;
import org.dromara.kgf.biz.support.SettlementCalculator;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Date;
import java.util.List;

/**
 * 分润规则：按租户一套，版本递增、只有一个生效版本；租户还没有规则时懒创建默认 v1（创作者 50 / 平台 20 / 网点 15 / 达人 15）。
 * 订单结算用下单当时生效的版本，之后改规则不影响已有结算。
 */
@Service
@RequiredArgsConstructor
public class KgfSplitRuleService {

    static final String ACTIVE = "1";
    static final String HISTORY = "0";

    private final KgfSplitRuleMapper ruleMapper;
    private final TransactionTemplate tx;

    public SplitRuleVo get() {
        return SplitRuleVo.from(active());
    }

    /** 当前生效的规则；没有则创建默认 v1。 */
    public KgfSplitRule active() {
        KgfSplitRule rule = findActive();
        return rule != null ? rule : createDefault();
    }

    public static SettlementCalculator.Rule toRule(KgfSplitRule r) {
        return new SettlementCalculator.Rule(r.getVersion(), r.getCreatorPct(), r.getPlatformPct(), r.getOutletPct(),
            r.getPromoterPct());
    }

    /** 保存新规则：四项合计必须为 100；返回新版本号。 */
    public VersionVo update(SplitRuleBo bo) {
        if (bo == null || bo.getCreatorPct() == null || bo.getPlatformPct() == null || bo.getOutletPct() == null
            || bo.getPromoterPct() == null) {
            throw new ServiceException("请填写四项份额：creatorPct、platformPct、outletPct、promoterPct");
        }
        SettlementCalculator.Rule candidate = new SettlementCalculator.Rule(0, bo.getCreatorPct(), bo.getPlatformPct(),
            bo.getOutletPct(), bo.getPromoterPct());
        try {
            candidate.validate();
        } catch (IllegalArgumentException e) {
            throw new ServiceException(e.getMessage());
        }

        int[] version = new int[1];
        try {
            tx.executeWithoutResult(status -> {
                version[0] = maxVersion() + 1;
                ruleMapper.update(null, new LambdaUpdateWrapper<KgfSplitRule>()
                    .eq(KgfSplitRule::getActive, ACTIVE)
                    .set(KgfSplitRule::getActive, HISTORY)
                    .set(KgfSplitRule::getUpdateTime, new Date()));
                ruleMapper.insert(rule(version[0], bo.getCreatorPct(), bo.getPlatformPct(), bo.getOutletPct(),
                    bo.getPromoterPct()));
            });
        } catch (DuplicateKeyException e) {
            throw new ServiceException("规则刚被其他人更新，请刷新后重试");
        }
        return new VersionVo(version[0]);
    }

    private KgfSplitRule findActive() {
        List<KgfSplitRule> rules = ruleMapper.selectList(new LambdaQueryWrapper<KgfSplitRule>()
            .eq(KgfSplitRule::getActive, ACTIVE)
            .orderByDesc(KgfSplitRule::getVersion)
            .last("limit 1"));
        return rules.isEmpty() ? null : rules.get(0);
    }

    private KgfSplitRule createDefault() {
        try {
            KgfSplitRule rule = rule(1, 50, 20, 15, 15);
            ruleMapper.insert(rule);
            return rule;
        } catch (DuplicateKeyException e) {
            KgfSplitRule existing = findActive();
            if (existing != null) {
                return existing;
            }
            throw new ServiceException("分润规则初始化失败，请重试");
        }
    }

    private int maxVersion() {
        List<Object> max = ruleMapper.selectObjs(new QueryWrapper<KgfSplitRule>().select("COALESCE(MAX(version), 0)"));
        return max.isEmpty() || max.get(0) == null ? 0 : ((Number) max.get(0)).intValue();
    }

    private static KgfSplitRule rule(int version, int creator, int platform, int outlet, int promoter) {
        KgfSplitRule rule = new KgfSplitRule();
        rule.setVersion(version);
        rule.setCreatorPct(creator);
        rule.setPlatformPct(platform);
        rule.setOutletPct(outlet);
        rule.setPromoterPct(promoter);
        rule.setActive(ACTIVE);
        return rule;
    }
}
