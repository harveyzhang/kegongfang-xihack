package org.dromara.kgf.biz.domain.vo;

/** 短试听结果；audioUrl 是短时内存 data URL，不是正式课程媒体。 */
public record VoicePreviewVo(String lang, String voiceId, String text, String audioUrl, long durationMs,
                             String fingerprint, boolean confirmed) {
}
