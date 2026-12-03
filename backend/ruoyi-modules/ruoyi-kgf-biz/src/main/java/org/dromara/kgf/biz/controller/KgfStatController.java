package org.dromara.kgf.biz.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.kgf.biz.domain.vo.StatOverviewVo;
import org.dromara.kgf.biz.service.KgfStatService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 工作台指标：登录即可访问。 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/kgf/stat")
public class KgfStatController {

    private final KgfStatService statService;

    @GetMapping("/overview")
    public R<StatOverviewVo> overview() {
        return R.ok(statService.overview());
    }
}
