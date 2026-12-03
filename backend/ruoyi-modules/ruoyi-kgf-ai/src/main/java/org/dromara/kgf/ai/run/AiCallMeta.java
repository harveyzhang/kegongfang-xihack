package org.dromara.kgf.ai.run;

import org.dromara.kgf.ai.prompt.RenderedPrompt;

/**
 * 一次 AI 调用的业务标识：场景与（可选的）提示词模板版本。
 */
public record AiCallMeta(String scene, String tplKey, Integer tplVersion) {

    public static AiCallMeta scene(String scene) {
        return new AiCallMeta(scene, null, null);
    }

    public static AiCallMeta prompt(String scene, RenderedPrompt prompt) {
        return new AiCallMeta(scene, prompt.key(), prompt.version());
    }

    public AiRunContext context(String model, int inputChars) {
        return new AiRunContext(scene, tplKey, tplVersion, model, inputChars);
    }
}
