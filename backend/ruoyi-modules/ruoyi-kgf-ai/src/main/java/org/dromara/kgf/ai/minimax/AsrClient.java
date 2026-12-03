package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.dromara.kgf.ai.minimax.asr.AsrRequest;
import org.dromara.kgf.ai.minimax.asr.AsrResult;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.ai.run.AiCallRunner;
import org.dromara.kgf.ai.run.RunMetrics;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MiniMax 语音识别（asr-1.0）：上传一段音频，返回文本与时长。用于数字人实时问答的「听」。
 */
@Component
@RequiredArgsConstructor
public class AsrClient {

    static final String PATH = "/v1/speech_to_text";

    private final MiniMaxTransport transport;
    private final MiniMaxProperties props;
    private final AiCallRunner runner;

    public AsrResult transcribe(AiCallMeta meta, AsrRequest request) {
        String model = props.getAsrModel();
        return runner.run(meta.context(model, 0), () -> call(model, request),
            result -> new RunMetrics(result.text(), (int) Math.ceil(result.durationSeconds()), 0,
                AiCost.asr(props.getPricing(), result.durationSeconds())));
    }

    private AsrResult call(String model, AsrRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("model", model);
        fields.put("response_format", "json");
        Map<String, String> headers = request.language() == null || request.language().isBlank()
            ? Map.of() : Map.of("language", request.language());
        JsonNode root = transport.postMultipart(Capability.ASR, PATH, fields, "file", request.fileName(),
            request.mime(), request.audio(), headers);
        return new AsrResult(root.path("text").asText(""), root.path("duration").asDouble(0));
    }
}
