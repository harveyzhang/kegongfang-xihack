package org.dromara.kgf.biz.domain.vo;

import java.time.Instant;

/** 受权限保护的短时预览地址；不返回永久对象键。 */
public record MediaAssetPreviewVo(String url, Instant expiresAt) {
}
