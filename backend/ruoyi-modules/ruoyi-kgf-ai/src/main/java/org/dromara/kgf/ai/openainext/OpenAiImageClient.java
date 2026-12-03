package org.dromara.kgf.ai.openainext;

import lombok.RequiredArgsConstructor;
import org.dromara.kgf.ai.minimax.AiApiException;
import org.dromara.kgf.ai.minimax.AiCost;
import org.dromara.kgf.ai.minimax.Capability;
import org.dromara.kgf.ai.minimax.image.ImageRequest;
import org.dromara.kgf.ai.minimax.image.ImageResult;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.ai.run.AiCallRunner;
import org.dromara.kgf.ai.run.RunMetrics;
import org.springframework.stereotype.Component;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class OpenAiImageClient {
    private final OpenAiNextTransport transport;
    private final OpenAiNextProperties props;
    private final AiCallRunner runner;

    public ImageResult generate(AiCallMeta meta, ImageRequest request) {
        if (request == null || request.prompt() == null || request.prompt().isBlank() || request.count() < 1 || request.count() > 9) {
            throw new IllegalArgumentException("图片提示词不能为空，数量须为 1–9");
        }
        String size = imageSize(request.aspectRatio());
        return runner.run(meta.context(props.getImageModel(), request.prompt().length()), () -> {
            var root = transport.postJson(Capability.IMAGE, "/v1/images/generations", Map.of("model", props.getImageModel(),
                "prompt", request.prompt(), "n", request.count(), "size", size, "response_format", "b64_json"));
            var images = new ArrayList<byte[]>();
            long total = 0;
            for (var item : root.path("data")) {
                if (images.size() >= request.count()) break;
                byte[] bytes;
                if (item.hasNonNull("b64_json") && !item.path("b64_json").asText().isBlank()) {
                    try { bytes = Base64.getDecoder().decode(item.path("b64_json").asText()); }
                    catch (IllegalArgumentException error) { throw new AiApiException("BAD_IMAGE", 200, "图片编码无效", null, false); }
                } else if (item.hasNonNull("url") && !item.path("url").asText().isBlank()) {
                    bytes = transport.download(item.path("url").asText());
                } else continue;
                total += bytes.length;
                if (bytes.length > 20 * 1024 * 1024 || total > 100L * 1024 * 1024) throw new AiApiException("TOO_LARGE", 200, "图片响应超过大小上限", null, false);
                if (bytes.length > 0) images.add(bytes);
            }
            if (images.isEmpty()) throw new AiApiException("EMPTY_IMAGE", 200, "未返回图片", null, false);
            return new ImageResult(images, 0);
        }, result -> new RunMetrics("images=" + result.images().size(), 0, result.images().size(),
            AiCost.perUnit(props.getImagePrice(), result.images().size())));
    }

    static String imageSize(String ratio) {
        if (ratio == null) throw new IllegalArgumentException("图片比例不能为空");
        return switch (ratio) {
            case "1:1" -> "1024x1024";
            case "16:9", "3:2", "4:3", "21:9" -> "1536x1024";
            case "9:16", "2:3", "3:4" -> "1024x1536";
            default -> throw new IllegalArgumentException("图片比例不受支持");
        };
    }
}
