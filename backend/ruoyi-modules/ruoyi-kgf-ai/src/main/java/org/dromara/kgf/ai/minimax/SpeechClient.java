package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.kgf.ai.minimax.speech.SpeechRequest;
import org.dromara.kgf.ai.minimax.speech.SpeechResult;
import org.dromara.kgf.ai.minimax.speech.SubtitleSegment;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.ai.run.AiCallRunner;
import org.dromara.kgf.ai.run.RunMetrics;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MiniMax 同步语音合成（T2A v2）：mp3 音频 + 句级字幕时间戳。
 * 计费的只是合成这一次调用：Run 记录在合成返回时就以成功落库（含费用）；字幕文件在记录之外另行下载（自带重试与总时限），
 * 下载失败只让字幕降级为空（调用方按句子切分估算时间），不会把已付费的合成记成失败，也不会逼调用方再付一次合成费用。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SpeechClient {

    static final String PATH = "/v1/t2a_v2";
    private static final Map<String, String> LANGUAGE_BOOST = Map.of("zh", "Chinese", "en", "English", "ja", "Japanese");

    private final MiniMaxTransport transport;
    private final MiniMaxProperties props;
    private final AiCallRunner runner;

    public SpeechResult synthesize(AiCallMeta meta, SpeechRequest request) {
        String model = props.getSpeechModel();
        Synthesis synthesis = runner.run(meta.context(model, request.text().length()), () -> call(model, request),
            result -> new RunMetrics(
                result.format() + " bytes=" + result.audio().length + " durationMs=" + result.durationMs()
                    + " subtitleFile=" + (!result.subtitleUrl().isEmpty()),
                result.billedChars(), 0, AiCost.speech(props.getPricing(), model, result.billedChars())));
        return new SpeechResult(synthesis.audio(), synthesis.format(), synthesis.durationMs(), synthesis.billedChars(),
            fetchSubtitles(synthesis.subtitleUrl()));
    }

    /** 合成接口返回的内容：音频与计费信息，加字幕文件地址（还没下载）。 */
    private record Synthesis(byte[] audio, String format, long durationMs, int billedChars, String subtitleUrl) {
    }

    private Synthesis call(String model, SpeechRequest request) {
        String voiceId = request.voiceId() != null ? request.voiceId() : props.getVoices().get(request.language());
        if (voiceId == null) {
            throw new IllegalArgumentException("没有为语言 " + request.language() + " 配置音色");
        }
        Map<String, Object> voice = new LinkedHashMap<>();
        voice.put("voice_id", voiceId);
        voice.put("speed", request.speed() != null ? request.speed() : 1.0);
        voice.put("vol", 1.0);
        voice.put("pitch", 0);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("text", request.text());
        body.put("stream", false);
        body.put("voice_setting", voice);
        body.put("audio_setting", Map.of("sample_rate", 32000, "bitrate", 128000, "format", "mp3", "channel", 1));
        body.put("language_boost", request.language() == null ? "auto" : LANGUAGE_BOOST.getOrDefault(request.language(), "auto"));
        body.put("subtitle_enable", true);
        body.put("subtitle_type", "sentence");
        body.put("output_format", "hex");
        body.put("aigc_watermark", props.isAigcWatermark());

        JsonNode root = transport.postJson(Capability.SPEECH, PATH, body);
        String hex = root.path("data").path("audio").asText("");
        if (hex.isEmpty()) {
            throw new AiApiException("EMPTY_AUDIO", 200, "语音合成未返回音频", null, false);
        }
        JsonNode extra = root.path("extra_info");
        return new Synthesis(HexFormat.of().parseHex(hex), extra.path("audio_format").asText("mp3"),
            extra.path("audio_length").asLong(0), extra.path("usage_characters").asInt(0),
            root.path("data").path("subtitle_file").asText(""));
    }

    /** 下载并解析字幕；失败（含重试后）降级为空列表并告警，调用方按句子切分估算时间。 */
    private List<SubtitleSegment> fetchSubtitles(String url) {
        if (url.isEmpty()) {
            return List.of();
        }
        try {
            return parseSubtitles(transport.downloadJson(url));
        } catch (RuntimeException e) {
            log.warn("字幕文件下载失败，字幕降级为空（合成已完成并已计费）: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * 字幕文件为 JSON 数组（或包在 subtitles / data 字段内），元素含 text、time_begin、time_end（毫秒）。
     */
    static List<SubtitleSegment> parseSubtitles(JsonNode root) {
        JsonNode items = root.isArray() ? root : root.has("subtitles") ? root.get("subtitles") : root.path("data");
        List<SubtitleSegment> segments = new ArrayList<>();
        for (JsonNode item : items) {
            segments.add(new SubtitleSegment(item.path("text").asText(""),
                Math.round(item.path("time_begin").asDouble(0)), Math.round(item.path("time_end").asDouble(0))));
        }
        return segments;
    }
}
