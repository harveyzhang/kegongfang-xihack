package org.dromara.kgf.ai.provider;

import lombok.RequiredArgsConstructor;
import org.dromara.kgf.ai.minimax.ImageClient;
import org.dromara.kgf.ai.minimax.image.ImageRequest;
import org.dromara.kgf.ai.minimax.image.ImageResult;
import org.dromara.kgf.ai.openainext.OpenAiImageClient;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ImageGeneration {
    private final AiProviderProperties providers;
    private final ImageClient minimax;
    private final OpenAiImageClient openAiNext;
    public ImageResult generate(AiCallMeta meta, ImageRequest request) {
        return switch (providers.getImage()) {
            case "minimax" -> minimax.generate(meta, request);
            case "openai-next" -> openAiNext.generate(meta, request);
            default -> throw new IllegalArgumentException("图片供应商配置无效");
        };
    }
}
