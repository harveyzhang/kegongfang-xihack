package org.dromara.kgf.ai.minimax.speech;

/**
 * 句级字幕：文本与起止时间（毫秒，相对音频起点）。
 */
public record SubtitleSegment(String text, long beginMs, long endMs) {
}
