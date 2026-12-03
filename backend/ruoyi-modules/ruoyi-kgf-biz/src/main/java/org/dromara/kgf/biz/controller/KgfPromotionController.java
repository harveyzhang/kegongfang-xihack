package org.dromara.kgf.biz.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.kgf.biz.domain.vo.PromotionVo;
import org.dromara.kgf.biz.service.KgfPromotionService;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** 本人私有宣传片入口；默认关闭，每次新建必须显式确认费用。 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/kgf/course/{courseId}/promotion")
public class KgfPromotionController {
    private final KgfPromotionService service;
    public record CreateBo(boolean costConfirmed, boolean newAttempt) { }

    @SaCheckPermission("kgf:course:query")
    @GetMapping
    public R<PromotionVo> get(@PathVariable Long courseId) { return R.ok(service.get(courseId)); }

    @SaCheckPermission("kgf:course:edit")
    @PostMapping
    public R<PromotionVo> create(@PathVariable Long courseId, @RequestBody CreateBo bo) {
        return R.ok(service.create(courseId, bo != null && bo.costConfirmed(), bo != null && bo.newAttempt()));
    }

    @SaCheckPermission("kgf:course:edit")
    @PostMapping("/refresh")
    public R<PromotionVo> refresh(@PathVariable Long courseId) { return R.ok(service.refresh(courseId)); }

    @SaCheckPermission("kgf:course:query")
    @GetMapping("/content")
    public ResponseEntity<Resource> content(@PathVariable Long courseId) {
        var payload = service.content(courseId);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(payload.contentType()))
            .cacheControl(CacheControl.noStore()).body(new ByteArrayResource(payload.bytes()));
    }
}
