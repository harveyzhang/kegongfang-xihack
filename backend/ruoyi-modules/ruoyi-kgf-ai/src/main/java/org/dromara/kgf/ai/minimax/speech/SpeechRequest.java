package org.dromara.kgf.ai.minimax.speech;

/**
 * 语音合成请求。language 取 zh / en / ja；voiceId 为空时按语言取配置音色；speed 为空时为 1.0。
 */
public record SpeechRequest(String text, String language, String voiceId, Double speed) {

    public static SpeechRequest of(String text, String language) {
        return new SpeechRequest(text, language, null, null);
    }
}
