package org.dromara.kgf.biz.domain.vo;

/** 点击追踪结果：同一会话同一追踪码只记一次，重复或追踪码无效时 counted 为 false。 */
public record TrackResultVo(boolean counted) {
}
