package org.dromara.kgf.ai.run;

public record AiRunContext(String scene, String tplKey, Integer tplVersion, String model, int inputChars) {
}
