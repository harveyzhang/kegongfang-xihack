package org.dromara.kgf.ai.openainext;

import lombok.RequiredArgsConstructor;
import org.dromara.kgf.ai.minimax.AiApiException;
import org.dromara.kgf.ai.minimax.AiCost;
import org.dromara.kgf.ai.minimax.Capability;
import org.dromara.kgf.ai.minimax.video.VideoRequest;
import org.dromara.kgf.ai.minimax.video.VideoTask;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.ai.run.AiCallRunner;
import org.dromara.kgf.ai.run.RunMetrics;
import org.springframework.stereotype.Component;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class SeedanceVideoClient {
    static final String PATH = "/seedance/api/v3/contents/generations/tasks";
    private final OpenAiNextTransport transport;
    private final OpenAiNextProperties props;
    private final AiCallRunner runner;

    public String create(AiCallMeta meta, VideoRequest request) {
        if (request == null || request.prompt() == null || request.prompt().isBlank() || request.durationSeconds() <= 0 || request.durationSeconds() > 30) {
            throw new IllegalArgumentException("视频提示词或时长无效");
        }
        if (request.firstFrame() != null && (request.firstFrame().length == 0 || request.firstFrame().length > 20 * 1024 * 1024
            || request.firstFrameMime() == null || !List.of("image/jpeg", "image/png", "image/webp").contains(request.firstFrameMime()))) {
            throw new IllegalArgumentException("首帧须为不超过 20 MB 的 JPEG、PNG 或 WebP");
        }
        return runner.run(meta.context(props.getVideoModel(), request.prompt().length()), () -> {
            var content = new ArrayList<Map<String, Object>>();
            content.add(Map.of("type", "text", "text", request.prompt()));
            if (request.firstFrame() != null) content.add(Map.of("type", "image_url", "role", "first_frame", "image_url",
                Map.of("url", "data:" + request.firstFrameMime() + ";base64," + Base64.getEncoder().encodeToString(request.firstFrame()))));
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", props.getVideoModel()); body.put("content", content);
            body.put("ratio", request.firstFrame() == null ? props.getVideoRatio() : "adaptive");
            body.put("duration", request.durationSeconds()); body.put("resolution", props.getVideoResolution());
            body.put("generate_audio", props.isGenerateAudio()); body.put("watermark", false);
            String id = transport.postJson(Capability.VIDEO, PATH, body).path("id").asText("");
            if (id.isBlank()) throw new AiApiException("EMPTY_TASK", 200, "视频任务未返回 id", null, false);
            return requireId(id);
        }, id -> new RunMetrics("task_id=" + id, 0, request.durationSeconds(), AiCost.perUnit(props.getVideoPricePerSecond(), request.durationSeconds())));
    }

    public VideoTask query(String id) {
        var root = transport.getJson(Capability.VIDEO, PATH + "/" + requireId(id));
        if (root.hasNonNull("id") && !id.equals(root.path("id").asText())) {
            throw new AiApiException("TASK_MISMATCH", 200, "供应商返回了不同任务编号", null, false);
        }
        String state = switch (root.path("status").asText()) {
            case "queued" -> "queued";
            case "running" -> "running";
            case "succeeded" -> "succeeded";
            case "failed", "cancelled", "expired" -> "failed";
            default -> throw new AiApiException("UNKNOWN_STATUS", 200, "视频任务返回未知状态", null, false);
        };
        String url = "succeeded".equals(state) ? root.path("content").path("video_url").asText("") : "";
        return new VideoTask(id, state, url.isBlank() ? null : url, "failed".equals(state) ? "OpenAI Next 视频任务失败" : null);
    }

    public byte[] download(VideoTask task) {
        if (task == null || !task.succeeded()) throw new IllegalStateException("视频任务未成功，不能下载");
        // 仅信任上游重新查询的 URL；不消费调用者传入的 fileId/签名地址。
        VideoTask latest = query(task.taskId());
        if (!latest.succeeded() || latest.fileId() == null) throw new AiApiException("EMPTY_FILE", 200, "视频结果已失效或尚未就绪", null, false);
        return transport.download(latest.fileId());
    }

    private static String requireId(String id) {
        if (id == null || !id.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,199}")) throw new IllegalArgumentException("视频任务编号无效");
        return id;
    }
}
