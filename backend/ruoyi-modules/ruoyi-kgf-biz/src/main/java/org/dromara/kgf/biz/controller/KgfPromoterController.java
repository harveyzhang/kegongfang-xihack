package org.dromara.kgf.biz.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.kgf.biz.domain.vo.PromoterOverviewVo;
import org.dromara.kgf.biz.service.KgfPromoterService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 达人概览：登录即可访问；达人账号只看自己绑定的渠道。 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/kgf/promoter")
public class KgfPromoterController {

    private final KgfPromoterService promoterService;

    @GetMapping("/overview")
    public R<PromoterOverviewVo> overview() {
        return R.ok(promoterService.overview());
    }
}
