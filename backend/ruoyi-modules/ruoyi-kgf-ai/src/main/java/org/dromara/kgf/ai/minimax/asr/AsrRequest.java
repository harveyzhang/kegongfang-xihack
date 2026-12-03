package org.dromara.kgf.ai.minimax.asr;

/**
 * 语音识别请求：音频字节、带扩展名的文件名（wav/mp3/ogg 等）、MIME、语种（zh/en/ja；为空时自动识别）。
 */
public record AsrRequest(byte[] audio, String fileName, String mime, String language) {
}
