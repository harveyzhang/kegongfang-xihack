package org.dromara.kgf.biz.domain.vo;

import java.util.List;

/** 可在课程生成前选择的讲师形象与声音档案目录；不暴露供应商凭据。 */
public record AvatarCatalogVo(List<AvatarVo> avatars, List<VoiceVo> voices) {
}
