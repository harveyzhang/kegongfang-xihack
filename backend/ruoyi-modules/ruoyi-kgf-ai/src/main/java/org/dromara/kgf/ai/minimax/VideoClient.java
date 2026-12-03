package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.dromara.kgf.ai.minimax.video.VideoRequest;
import org.dromara.kgf.ai.minimax.video.VideoTask;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.ai.run.AiCallRunner;
import org.dromara.kgf.ai.run.RunMetrics;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MiniMax 海螺视频（v1 异步；Token Plan 视频额度覆盖，不用 H3）：创建任务（写 Run 记录，按单条刊例价估算成本）、
 * 查询状态（不计费、不记录）、按 file_id 换取下载地址并下载成片。
 */
@Component
@RequiredArgsConstructor
public class VideoClient {

    static final String CREATE_PATH = "/v1/video_generation";
    static final String QUERY_PATH = "/v1/query/video_generation?task_id=";
    static final String FILE_PATH = "/v1/files/retrieve?file_id=";

    private final MiniMaxTransport transport;
    private final MiniMaxProperties props;
    private final AiCallRunner runner;

    public String create(AiCallMeta meta, VideoRequest request) {
        String model = props.getVideoModel();
        return runner.run(meta.context(model, request.prompt().length()), () -> submit(model, request),
            taskId -> new RunMetrics("task_id=" + taskId, 0, request.durationSeconds(),
                AiCost.video(props.getPricing(), request.durationSeconds())));
    }

    public VideoTask query(String taskId) {
        JsonNode root = transport.getJson(Capability.VIDEO, QUERY_PATH + URLEncoder.encode(taskId, StandardCharsets.UTF_8));
        String status = switch (root.path("status").asText("")) {
            case "Success" -> "succeeded";
            case "Fail" -> "failed";
            case "Processing" -> "running";
            default -> "queued";
        };
        String fileId = root.path("file_id").asText("");
        return new VideoTask(taskId, status, fileId.isEmpty() ? null : fileId,
            "failed".equals(status) ? "MiniMax 视频任务失败" : null);
    }

    public byte[] download(VideoTask task) {
        if (!task.succeeded() || task.fileId() == null) {
            throw new IllegalStateException("视频任务未成功，不能下载：" + task);
        }
        String url = transport.getJson(Capability.VIDEO, FILE_PATH + URLEncoder.encode(task.fileId(), StandardCharsets.UTF_8))
            .path("file").path("download_url").asText("");
        if (url.isEmpty()) {
            throw new AiApiException("EMPTY_FILE", 200, "视频文件未返回下载地址", null, false);
        }
        return transport.download(url);
    }

    private String submit(String model, VideoRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("prompt", request.prompt());
        body.put("duration", request.durationSeconds());
        body.put("resolution", props.getVideoResolution());
        body.put("prompt_optimizer", true);
        body.put("aigc_watermark", props.isAigcWatermark());
        if (request.firstFrame() != null) {
            body.put("first_frame_image", "data:" + request.firstFrameMime() + ";base64,"
                + Base64.getEncoder().encodeToString(request.firstFrame()));
        }
        String taskId = transport.postJson(Capability.VIDEO, CREATE_PATH, body).path("task_id").asText("");
        if (taskId.isEmpty()) {
            throw new AiApiException("EMPTY_TASK", 200, "视频任务未返回 task_id", null, false);
        }
        return taskId;
    }
}
