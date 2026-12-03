package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.dromara.kgf.ai.minimax.music.MusicRequest;
import org.dromara.kgf.ai.minimax.music.MusicResult;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.ai.run.AiCallRunner;
import org.dromara.kgf.ai.run.RunMetrics;
import org.springframework.stereotype.Component;

import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MiniMax 音乐生成（纯音乐背景乐）。Key 按 Capability.MUSIC 选取，可配置为 M Plan 订阅 Key（计划2裁定 P2-R3）。
 */
@Component
@RequiredArgsConstructor
public class MusicClient {

    static final String PATH = "/v1/music_generation";

    private final MiniMaxTransport transport;
    private final MiniMaxProperties props;
    private final AiCallRunner runner;

    public MusicResult generate(AiCallMeta meta, MusicRequest request) {
        String model = props.getMusicModel();
        return runner.run(meta.context(model, request.prompt().length()), () -> call(model, request),
            result -> new RunMetrics(result.format() + " bytes=" + result.audio().length + " durationMs=" + result.durationMs(),
                0, 1, AiCost.perUnit(props.getPricing().getMusicPerTrack(), 1)));
    }

    private MusicResult call(String model, MusicRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("prompt", request.prompt());
        body.put("is_instrumental", true);
        body.put("output_format", "hex");
        body.put("audio_setting", Map.of("sample_rate", 44100, "bitrate", 256000, "format", "mp3"));
        body.put("aigc_watermark", props.isAigcWatermark());
        JsonNode root = transport.postJson(Capability.MUSIC, PATH, body);
        String hex = root.path("data").path("audio").asText("");
        if (hex.isEmpty()) {
            throw new AiApiException("EMPTY_AUDIO", 200, "音乐生成未返回音频", null, false);
        }
        JsonNode extra = root.path("extra_info");
        long duration = extra.path("music_duration").asLong(extra.path("audio_length").asLong(0));
        return new MusicResult(HexFormat.of().parseHex(hex), extra.path("audio_format").asText("mp3"), duration);
    }
}
