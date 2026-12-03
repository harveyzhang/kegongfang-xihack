package org.dromara.kgf.ai.minimax.asr;

/**
 * 语音识别结果：文本与音频时长（秒，计费依据）。
 */
public record AsrResult(String text, double durationSeconds) {
}
