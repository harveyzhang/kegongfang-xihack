package org.dromara.kgf.biz.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.kgf.biz.domain.vo.AvatarVo;
import org.dromara.kgf.biz.domain.vo.AvatarCatalogVo;
import org.dromara.kgf.biz.service.KgfAvatarService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 讲师形象预设。 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/kgf/avatar")
public class KgfAvatarController {

    private final KgfAvatarService avatarService;

    /** 读取现有预设目录；只读，不触发生成或外部 AI 调用。 */
    @SaCheckPermission("kgf:course:add")
    @GetMapping("/presets")
    public R<AvatarCatalogVo> presets() {
        return R.ok(new AvatarCatalogVo(avatarService.presets(), avatarService.voices()));
    }

    /** 按需读取 MiniMax 音色目录；失败时返回平台预置并带 warning，不阻断课程创建。 */
    @SaCheckPermission("kgf:course:query")
    @GetMapping("/voices")
    public R<org.dromara.kgf.biz.domain.vo.VoiceCatalogVo> voices() {
        return R.ok(avatarService.voiceCatalog());
    }

    /** 生成 4 张写实职业照预设（2 男 2 女）；幂等，已有的不重复生成。耗时约半分钟，同步返回。 */
    @SaCheckPermission("kgf:course:add")
    @PostMapping("/presets/generate")
    public R<List<AvatarVo>> generatePresets() {
        return R.ok(avatarService.generatePresets());
    }
}
