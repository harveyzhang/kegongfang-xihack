package org.dromara.kgf.biz.domain.vo;

/** 本人管理用背景音乐概要；URL 是受保护的内容接口，不包含私有对象键。 */
public record BackgroundMusicVo(Long mediaId, String url, long durationSeconds, double volume,
                                String scope, String rightsStatement, String displayName) { }
