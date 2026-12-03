package org.dromara.kgf.ai.minimax.music;

/**
 * 音乐生成结果：音频字节、格式、时长（毫秒，接口未返回时为 0）。
 */
public record MusicResult(byte[] audio, String format, long durationMs) {
}
