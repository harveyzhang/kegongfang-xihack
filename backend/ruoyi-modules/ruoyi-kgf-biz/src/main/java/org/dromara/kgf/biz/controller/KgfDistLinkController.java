package org.dromara.kgf.biz.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.kgf.biz.domain.bo.DistLinkBo;
import org.dromara.kgf.biz.domain.vo.DistLinkVo;
import org.dromara.kgf.biz.service.KgfDistLinkService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 课程的分发链接：生成（AI 分平台文案，经两道合规）与列表。 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/kgf/course")
public class KgfDistLinkController {

    private final KgfDistLinkService distLinkService;

    /** 为已发布课程和达人渠道生成分发链接；同一课程同一渠道已有链接时直接返回（regenerate=true 才重新生成文案）。 */
    @SaCheckPermission("kgf:dist:add")
    @PostMapping("/{id}/dist-link")
    public R<DistLinkVo> create(@PathVariable Long id, @RequestBody DistLinkBo bo) {
        return R.ok(distLinkService.create(id, bo));
    }

    /** 课程的全部分发链接，含点击数、订单数与佣金合计。 */
    @SaCheckPermission("kgf:dist:list")
    @GetMapping("/{id}/dist-link/list")
    public R<List<DistLinkVo>> list(@PathVariable Long id) {
        return R.ok(distLinkService.list(id));
    }
}
