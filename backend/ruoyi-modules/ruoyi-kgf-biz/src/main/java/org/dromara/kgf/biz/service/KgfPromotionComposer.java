package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;

/** 只把已生成的视频与当前课程音轨本地合成；不是口型驱动或真人视频生成器。 */
@Component
public class KgfPromotionComposer {
    private static final int MAX_BYTES = 100 * 1024 * 1024;
    private static final Map<String,String> AUDIO_FORMATS = Map.of("audio/wav","wav", "audio/x-wav","wav", "audio/mpeg","mp3", "audio/ogg","ogg", "audio/webm","matroska", "audio/mp4","mov");
    private final KgfMediaInspector inspector;
    private final String ffmpeg;
    private final Semaphore slots = new Semaphore(2);
    public KgfPromotionComposer(KgfMediaInspector inspector, @Value("${kgf.media-inspection.ffmpeg-path:ffmpeg}") String ffmpeg) {
        this.inspector = inspector; this.ffmpeg = ffmpeg;
    }
    public byte[] compose(byte[] video, byte[] audio, String audioContentType, double volume) {
        if (video == null || audio == null || video.length == 0 || audio.length == 0 || video.length > MAX_BYTES || audio.length > MAX_BYTES) throw new ServiceException("宣传短片音视频为空或超过 100 MB");
        if (!Double.isFinite(volume) || volume < 0 || volume > 1 || !AUDIO_FORMATS.containsKey(audioContentType)) throw new ServiceException("宣传短片音轨格式或音量无效");
        if (!slots.tryAcquire()) throw new ServiceException("正在合成其他短片，请稍后续查原任务");
        Path dir = null;
        try {
            var metadata = inspector.inspect("avatar", "video/mp4", video);
            if (metadata.durationSeconds() == null || metadata.durationSeconds() < 10) throw new ServiceException("宣传视频不足 10 秒，请核对原生成任务");
            inspector.inspect("voice", audioContentType, audio);
            dir = Files.createTempDirectory("kgf-promotion-");
            Path videoFile=dir.resolve("video.mp4"), audioFile=dir.resolve("audio.media"), output=dir.resolve("result.mp4");
            Files.write(videoFile,video);Files.write(audioFile,audio);
            inspector.run(List.of(ffmpeg,"-v","error","-nostdin","-xerror","-threads","1","-filter_threads","1",
                "-protocol_whitelist","file,pipe","-enable_drefs","0","-use_absolute_path","0","-f","mov","-i",videoFile.toString(),
                "-stream_loop","-1","-protocol_whitelist","file,pipe","-f",AUDIO_FORMATS.get(audioContentType),"-i",audioFile.toString(),
                "-map","0:v:0","-map","1:a:0","-map_metadata","-1",
                "-vf","scale=-2:768,fps=24","-af","volume="+Double.toString(volume)+",apad","-t","10",
                "-c:v","libx264","-preset","veryfast","-crf","23","-pix_fmt","yuv420p","-threads","1",
                "-c:a","aac","-b:a","128k","-movflags","+faststart","-metadata","comment=AI generated promotional video; audio from course",
                "-fs",Integer.toString(MAX_BYTES),"-y",output.toString()));
            if (!Files.exists(output) || Files.size(output) == 0 || Files.size(output) >= MAX_BYTES) throw new ServiceException("宣传短片合成失败或输出过大");
            byte[] result=Files.readAllBytes(output);
            var checked=inspector.inspect("avatar","video/mp4",result);
            if (checked.durationSeconds() == null || checked.durationSeconds() < 10 || checked.durationSeconds() > 11) throw new ServiceException("宣传短片输出时长不符合要求");
            return result;
        } catch (IOException e) { throw new ServiceException("宣传短片临时文件处理失败"); }
        finally {
            if (dir != null) {
                var remaining = new java.util.ArrayList<Path>();
                for (String name : List.of("video.mp4", "audio.media", "result.mp4")) {
                    Path file = dir.resolve(name);
                    try { Files.deleteIfExists(file); } catch (IOException ignored) { remaining.add(file); }
                }
                try { Files.deleteIfExists(dir); }
                catch (IOException ignored) {
                    // deleteOnExit逆序执行：先登记父目录，再登记尚未清理的文件。
                    dir.toFile().deleteOnExit();
                    remaining.forEach(file -> file.toFile().deleteOnExit());
                }
            }
            slots.release();
        }
    }
}
