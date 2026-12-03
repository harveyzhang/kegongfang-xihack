package org.dromara.kgf.biz.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.kgf.biz.domain.bo.SplitRuleBo;
import org.dromara.kgf.biz.domain.vo.SplitRuleVo;
import org.dromara.kgf.biz.domain.vo.VersionVo;
import org.dromara.kgf.biz.service.KgfSplitRuleService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 分润规则：读取当前生效版本、保存新版本（四项合计必须为 100）。 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/kgf/split-rule")
public class KgfSplitRuleController {

    private final KgfSplitRuleService splitRuleService;

    @SaCheckPermission("kgf:order:list")
    @GetMapping
    public R<SplitRuleVo> get() {
        return R.ok(splitRuleService.get());
    }

    /** 保存后生成新版本并生效；已有订单的结算不变。返回新版本号。 */
    @SaCheckPermission("kgf:order:rule")
    @PutMapping
    public R<VersionVo> update(@RequestBody SplitRuleBo bo) {
        return R.ok(splitRuleService.update(bo));
    }
}
