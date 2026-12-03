package org.dromara.kgf.biz.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.kgf.biz.domain.bo.MediaAssetBo;
import org.dromara.kgf.biz.domain.bo.MediaConsentBo;
import org.dromara.kgf.biz.domain.vo.MediaAssetVo;
import org.dromara.kgf.biz.domain.vo.MediaAuditVo;
import org.dromara.kgf.biz.service.KgfMediaAssetService;
import org.dromara.kgf.biz.domain.vo.MediaAssetPreviewVo;
import org.dromara.kgf.biz.domain.vo.CourseAssetRefVo;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 真人讲师资产契约（P1-P3）。媒体进入私有对象存储，发布前只允许有效授权版本。
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/kgf/media-asset")
public class KgfMediaAssetController {

    private final KgfMediaAssetService service;

    /** 关闭功能或未迁移时也能读取配置状态，权限与素材列表一致。 */
    @SaCheckPermission("kgf:course:query")
    @GetMapping("/status")
    public R<KgfMediaAssetService.Status> status() {
        return R.ok(service.status());
    }

    @SaCheckPermission("kgf:course:add")
    @PostMapping
    public R<MediaAssetVo> create(@RequestBody MediaAssetBo bo) {
        return R.ok(service.create(bo));
    }

    @SaCheckPermission("kgf:course:add")
    @PostMapping("/upload")
    public R<MediaAssetVo> upload(@RequestPart("file") MultipartFile file,
                                  @RequestParam String kind,
                                  @RequestParam String displayName,
                                  @RequestParam String sha256,
                                  @RequestParam(required = false) Long durationSeconds) {
        return R.ok(service.upload(kind, displayName, file, sha256, durationSeconds));
    }

    @SaCheckPermission("kgf:course:query")
    @GetMapping("/list")
    public R<List<MediaAssetVo>> list() {
        return R.ok(service.list());
    }

    @SaCheckPermission("kgf:course:query")
    @GetMapping("/{id}")
    public R<MediaAssetVo> get(@PathVariable Long id) {
        return R.ok(service.get(id));
    }

    @SaCheckPermission("kgf:course:query")
    @GetMapping("/{id}/preview")
    public R<MediaAssetPreviewVo> preview(@PathVariable Long id) {
        return R.ok(service.preview(id));
    }

    @SaCheckPermission("kgf:course:edit")
    @PostMapping("/{assetId}/course/{courseId}/bind")
    public R<CourseAssetRefVo> bindCourseAsset(@PathVariable Long assetId, @PathVariable Long courseId,
                                               @RequestParam String role) {
        return R.ok(service.bindCourseAsset(courseId, assetId, role));
    }

    @SaCheckPermission("kgf:course:edit")
    @DeleteMapping("/course/{courseId}/refs/{role}")
    public R<Void> unbindCourseAsset(@PathVariable Long courseId, @PathVariable String role) {
        service.unbindCourseAsset(courseId, role);
        return R.ok();
    }

    @SaCheckPermission("kgf:course:query")
    @GetMapping("/course/{courseId}/refs")
    public R<List<CourseAssetRefVo>> courseAssets(@PathVariable Long courseId) {
        return R.ok(service.courseAssets(courseId));
    }

    @SaCheckPermission("kgf:course:edit")
    @PostMapping("/{id}/consent")
    public R<MediaAssetVo> consent(@PathVariable Long id, @RequestBody MediaConsentBo bo) {
        return R.ok(service.consent(id, bo));
    }

    @SaCheckPermission("kgf:course:edit")
    @PostMapping("/{id}/revoke")
    public R<MediaAssetVo> revoke(@PathVariable Long id) {
        return R.ok(service.revoke(id));
    }

    @SaCheckPermission("kgf:course:remove")
    @DeleteMapping("/{id}")
    public R<MediaAssetVo> delete(@PathVariable Long id) {
        return R.ok(service.delete(id));
    }

    @SaCheckPermission("kgf:course:edit")
    @PostMapping("/{id}/retry")
    public R<MediaAssetVo> retry(@PathVariable Long id) {
        return R.ok(service.retry(id));
    }

    @SaCheckPermission("kgf:course:remove")
    @DeleteMapping("/{id}/object")
    public R<MediaAssetVo> deleteObject(@PathVariable Long id) {
        return R.ok(service.deleteObject(id));
    }

    @SaCheckPermission("kgf:course:query")
    @GetMapping("/{id}/audit")
    public R<List<MediaAuditVo>> audit(@PathVariable Long id) {
        return R.ok(service.audit(id));
    }
}
