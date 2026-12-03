package org.dromara.kgf.ai.minimax.speech;

import java.util.List;

/**
 * 语音合成结果：音频字节、格式、时长（毫秒）、计费字符数、句级字幕。
 */
public record SpeechResult(byte[] audio, String format, long durationMs, int billedChars, List<SubtitleSegment> subtitles) {
}
