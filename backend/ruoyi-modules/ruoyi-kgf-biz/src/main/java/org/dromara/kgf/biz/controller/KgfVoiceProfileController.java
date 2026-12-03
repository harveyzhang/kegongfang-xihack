package org.dromara.kgf.biz.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.kgf.biz.domain.bo.VoiceProfileBo;
import org.dromara.kgf.biz.domain.vo.VoiceProfileVo;
import org.dromara.kgf.biz.service.KgfVoiceProfileAvailability;
import org.dromara.kgf.biz.service.KgfVoiceProfileService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/kgf/voice-profile")
public class KgfVoiceProfileController {
    private final KgfVoiceProfileService service;

    @GetMapping("/capabilities")
    @SaCheckPermission("kgf:course:query")
    public R<KgfVoiceProfileAvailability.Capabilities> capabilities() { return R.ok(service.capabilities()); }

    @GetMapping("/list")
    @SaCheckPermission("kgf:course:query")
    public R<List<VoiceProfileVo>> list() { return R.ok(service.list()); }

    @PostMapping
    @SaCheckPermission("kgf:course:publish")
    public R<VoiceProfileVo> create(@RequestBody VoiceProfileBo request) { return R.ok(service.create(request)); }

    @GetMapping("/{id}")
    @SaCheckPermission("kgf:course:query")
    public R<VoiceProfileVo> get(@PathVariable Long id) { return R.ok(service.get(id)); }

    @PostMapping("/{id}/revoke")
    @SaCheckPermission("kgf:course:edit")
    public R<VoiceProfileVo> revoke(@PathVariable Long id) { return R.ok(service.revoke(id)); }

    @PostMapping("/{id}/retry")
    @SaCheckPermission("kgf:course:publish")
    public R<VoiceProfileVo> retry(@PathVariable Long id) { return R.ok(service.retry(id)); }

    @PostMapping("/{id}/reconcile")
    @SaCheckPermission("kgf:course:publish")
    public R<VoiceProfileVo> reconcile(@PathVariable Long id) { return R.ok(service.reconcile(id)); }
}
