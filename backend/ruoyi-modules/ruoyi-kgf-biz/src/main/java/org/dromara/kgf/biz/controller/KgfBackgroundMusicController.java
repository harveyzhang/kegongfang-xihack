package org.dromara.kgf.biz.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.kgf.biz.domain.vo.BackgroundMusicVo;
import org.dromara.kgf.biz.service.KgfBackgroundMusicService;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** 课程背景音乐的本人管理入口；授权字段属于用户自声明，不代表平台版权审核。 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/kgf/course/{courseId}/background-music")
public class KgfBackgroundMusicController {
    private final KgfBackgroundMusicService service;

    @SaCheckPermission("kgf:course:edit")
    @PostMapping
    public R<BackgroundMusicVo> upload(@PathVariable Long courseId, @RequestPart("file") MultipartFile file,
                                      @RequestParam(defaultValue = "false") boolean rightsConfirmed,
                                      @RequestParam(defaultValue = "") String scope,
                                      @RequestParam(defaultValue = "0.2") double volume) {
        return R.ok(service.upload(courseId, file, rightsConfirmed, scope, volume));
    }

    @SaCheckPermission("kgf:course:query")
    @GetMapping
    public R<BackgroundMusicVo> get(@PathVariable Long courseId) { return R.ok(service.get(courseId)); }

    @SaCheckPermission("kgf:course:query")
    @GetMapping("/content")
    public ResponseEntity<Resource> content(@PathVariable Long courseId) {
        var payload = service.content(courseId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .contentType(MediaType.parseMediaType(payload.contentType())).body(new ByteArrayResource(payload.bytes()));
    }

    @SaCheckPermission("kgf:course:edit")
    @DeleteMapping
    public R<Void> remove(@PathVariable Long courseId) { service.remove(courseId); return R.ok(); }
}
