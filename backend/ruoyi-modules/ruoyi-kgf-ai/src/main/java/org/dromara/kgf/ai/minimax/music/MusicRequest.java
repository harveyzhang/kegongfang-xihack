package org.dromara.kgf.ai.minimax.music;

/**
 * 背景音乐请求：只生成纯音乐，prompt 描述风格、情绪与场景（1–2000 字符）。
 */
public record MusicRequest(String prompt) {
}
