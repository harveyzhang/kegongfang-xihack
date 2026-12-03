package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.dromara.kgf.ai.minimax.image.ImageRequest;
import org.dromara.kgf.ai.minimax.image.ImageResult;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.ai.run.AiCallRunner;
import org.dromara.kgf.ai.run.RunMetrics;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MiniMax 文生图（image-01），以 base64 取回图片字节。
 */
@Component
@RequiredArgsConstructor
public class ImageClient {

    static final String PATH = "/v1/image_generation";

    private final MiniMaxTransport transport;
    private final MiniMaxProperties props;
    private final AiCallRunner runner;

    public ImageResult generate(AiCallMeta meta, ImageRequest request) {
        String model = props.getImageModel();
        return runner.run(meta.context(model, request.prompt().length()), () -> call(model, request),
            result -> new RunMetrics("images=" + result.images().size() + " blocked=" + result.blocked(),
                0, result.images().size(), AiCost.perUnit(props.getPricing().getImagePerImage(), result.images().size())));
    }

    private ImageResult call(String model, ImageRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("prompt", request.prompt());
        body.put("aspect_ratio", request.aspectRatio());
        body.put("n", request.count());
        body.put("response_format", "base64");
        body.put("prompt_optimizer", false);
        body.put("aigc_watermark", props.isAigcWatermark());
        JsonNode root = transport.postJson(Capability.IMAGE, PATH, body);
        List<byte[]> images = new ArrayList<>();
        for (JsonNode item : root.path("data").path("image_base64")) {
            images.add(Base64.getDecoder().decode(item.asText()));
        }
        int blocked = root.path("metadata").path("failed_count").asInt(0);
        if (images.isEmpty()) {
            throw new AiApiException("EMPTY_IMAGE", 200, "未返回图片（内容安全拦截 " + blocked + " 张）", null, false);
        }
        return new ImageResult(images, blocked);
    }
}
