package org.dromara.kgf.biz.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.kgf.biz.domain.bo.ClaimBo;
import org.dromara.kgf.biz.domain.vo.ClaimVo;
import org.dromara.kgf.biz.domain.vo.KitVo;
import org.dromara.kgf.biz.service.KgfKitService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 实训包：生成、查看、网点领取与领取记录。 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/kgf")
public class KgfKitController {

    private final KgfKitService kitService;

    /** 为已发布课程生成实训包（教案、练习、教师指南）；当前课程版本已有时直接返回，regenerate=true 才重新生成。 */
    @SaCheckPermission("kgf:kit:add")
    @PostMapping("/course/{id}/training-kit")
    public R<KitVo> generate(@PathVariable Long id,
                             @RequestParam(value = "regenerate", defaultValue = "false") boolean regenerate) {
        return R.ok(kitService.generate(id, regenerate));
    }

    /** 课程最新版本的实训包；还没有时 data 为 null。 */
    @SaCheckPermission("kgf:kit:query")
    @GetMapping("/course/{id}/training-kit")
    public R<KitVo> latest(@PathVariable Long id) {
        return R.ok(kitService.latestOf(id));
    }

    @SaCheckPermission("kgf:kit:query")
    @GetMapping("/training-kit/{id}")
    public R<KitVo> get(@PathVariable Long id) {
        return R.ok(kitService.get(id));
    }

    /** 网点领取：同一网点对同一实训包只能领取一次。 */
    @SaCheckPermission("kgf:kit:claim")
    @PostMapping("/training-kit/{id}/claim")
    public R<ClaimVo> claim(@PathVariable Long id, @RequestBody ClaimBo bo) {
        return R.ok(kitService.claim(id, bo == null ? null : bo.getOutletChannelId(), LoginHelper.getUserId()));
    }

    @SaCheckPermission("kgf:kit:claim")
    @GetMapping("/training-kit/{id}/claims")
    public R<List<ClaimVo>> claims(@PathVariable Long id) {
        return R.ok(kitService.claims(id));
    }
}
