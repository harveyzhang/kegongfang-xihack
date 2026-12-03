package org.dromara.kgf.ai.provider;

import lombok.RequiredArgsConstructor;
import org.dromara.kgf.ai.minimax.VideoClient;
import org.dromara.kgf.ai.minimax.video.VideoRequest;
import org.dromara.kgf.ai.minimax.video.VideoTask;
import org.dromara.kgf.ai.openainext.SeedanceVideoClient;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class VideoGeneration {
    private final AiProviderProperties providers;
    private final VideoClient minimax;
    private final SeedanceVideoClient seedance;
    public String create(AiCallMeta meta, VideoRequest request) {
        return switch (providers.getVideo()) {
            case "minimax" -> "minimax:" + minimax.create(meta, request);
            case "openai-next" -> "seedance:" + seedance.create(meta, request);
            default -> throw new IllegalArgumentException("视频供应商配置无效");
        };
    }
    public VideoTask query(String ref) {
        Ref parsed = parse(ref);
        VideoTask result = parsed.seedance ? seedance.query(parsed.id) : minimax.query(parsed.id);
        return new VideoTask(ref, result.status(), result.fileId(), result.errorMessage());
    }
    public byte[] download(VideoTask task) {
        if (task == null) throw new IllegalArgumentException("视频任务不能为空");
        Ref parsed = parse(task.taskId());
        VideoTask raw = new VideoTask(parsed.id, task.status(), task.fileId(), task.errorMessage());
        return parsed.seedance ? seedance.download(raw) : minimax.download(raw);
    }
    private record Ref(boolean seedance, String id) { }
    private static Ref parse(String ref) {
        if (ref == null || ref.isBlank()) throw new IllegalArgumentException("视频任务编号不能为空");
        int colon = ref.indexOf(':');
        if (colon < 0) return new Ref(false, ref);
        String id = ref.substring(colon + 1);
        if (id.isBlank() || id.contains(":")) throw new IllegalArgumentException("视频任务编号无效");
        return switch (ref.substring(0, colon)) {
            case "minimax" -> new Ref(false, id);
            case "seedance" -> new Ref(true, id);
            default -> throw new IllegalArgumentException("视频任务供应商前缀无效");
        };
    }
}
