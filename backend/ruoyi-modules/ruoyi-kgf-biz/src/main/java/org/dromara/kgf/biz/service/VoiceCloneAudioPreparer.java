package org.dromara.kgf.biz.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.biz.domain.KgfMediaAsset;
import org.dromara.kgf.biz.support.CourseJson;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;

/** 在本机有界解码并提取原始人声音轨，不改变身份，也不把长视频静默截断后外传。 */
@Component
public class VoiceCloneAudioPreparer {
    private static final int SAMPLE_RATE = 16_000;
    private static final int MAX_DURATION_SECONDS = 300;
    private static final long MAX_INPUT_BYTES = 100L * 1024 * 1024;
    private static final int MAX_OUTPUT_BYTES = 20_000_000;
    private final KgfMediaInspector inspector;
    private final String ffprobe;
    private final String ffmpeg;
    private final Semaphore slots = new Semaphore(1);

    public VoiceCloneAudioPreparer(KgfMediaInspector inspector,
                                  @Value("${kgf.media-inspection.ffprobe-path:ffprobe}") String ffprobe,
                                  @Value("${kgf.media-inspection.ffmpeg-path:ffmpeg}") String ffmpeg) {
        this.inspector = inspector;
        this.ffprobe = ffprobe;
        this.ffmpeg = ffmpeg;
    }

    public record Prepared(byte[] bytes, String contentType, long durationMillis) { }

    public boolean available() {
        if (!slots.tryAcquire()) return false;
        try {
            inspector.run(List.of(ffprobe, "-version"));
            inspector.run(List.of(ffmpeg, "-version"));
            return true;
        } catch (RuntimeException failure) {
            return false;
        } finally {
            slots.release();
        }
    }

    public Prepared prepare(KgfMediaAsset source, byte[] bytes) {
        if (source == null || source.getContentType() == null
            || !(source.getContentType().startsWith("audio/") || source.getContentType().startsWith("video/"))) {
            throw new ServiceException("请选择已授权的音频或带声音的视频");
        }
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_INPUT_BYTES) {
            throw new ServiceException("源素材为空或超过 100 MB");
        }
        List<String> inputOptions = KgfMediaInspector.inputOptionsFor(source.getContentType());
        if (!slots.tryAcquire()) throw new ServiceException("声音素材正在解析，请稍后重试", 503);
        Path input = null;
        Path output = null;
        try {
            input = Files.createTempFile("kgf-voice-source-", ".media");
            Files.write(input, bytes);
            List<String> probe = new ArrayList<>(List.of(ffprobe, "-v", "error", "-threads", "1"));
            probe.addAll(inputOptions);
            probe.addAll(List.of("-show_entries", "format=duration:stream=codec_type,duration:stream_disposition=attached_pic",
                "-of", "json", input.toString()));
            var metadata = CourseJson.mapper().readTree(inspector.run(probe));
            double longest = seconds(metadata.path("format").path("duration"));
            int audioStreams = 0;
            int videoStreams = 0;
            for (var stream : metadata.path("streams")) {
                if (stream.path("disposition").path("attached_pic").asInt() == 1) continue;
                if ("audio".equals(stream.path("codec_type").asText())) audioStreams++;
                if ("video".equals(stream.path("codec_type").asText())) videoStreams++;
                longest = Math.max(longest, seconds(stream.path("duration")));
            }
            if (audioStreams == 0) throw new ServiceException("素材没有可用音轨，请上传有声音的文件");
            if (audioStreams > 1) throw new ServiceException("素材含多个音轨，请保留一个清晰人声音轨后重新上传");
            if (videoStreams > 1) throw new ServiceException("素材含多个视频轨，请保留一个画面轨道后重新上传");
            if (longest > MAX_DURATION_SECONDS) throw tooLong();
            // 包含纯音频的时间空洞；先验证完整共同时间轴，再进行有上限的 PCM 转换。
            verifyTimelineDuration(input, inputOptions, videoStreams > 0);
            output = Files.createTempFile("kgf-voice-prepared-", ".wav");
            List<String> command = decodeCommand(input, inputOptions);
            command.addAll(List.of("-map", "0:a:0", "-vn", "-ac", "1", "-ar", Integer.toString(SAMPLE_RATE),
                "-c:a", "pcm_s16le", "-threads", "1", "-t", "301", "-fs", Integer.toString(MAX_OUTPUT_BYTES),
                "-y", output.toString()));
            inspector.run(command);
            if (Files.size(output) > MAX_OUTPUT_BYTES) throw new ServiceException("转换后的声音超过 20 MB");
            byte[] wav = Files.readAllBytes(output);
            try (var audio = AudioSystem.getAudioInputStream(new ByteArrayInputStream(wav))) {
                var format = audio.getFormat();
                if (!AudioFormat.Encoding.PCM_SIGNED.equals(format.getEncoding()) || format.getChannels() != 1
                    || format.getSampleRate() != SAMPLE_RATE || format.getSampleSizeInBits() != 16
                    || format.getFrameSize() != 2 || format.isBigEndian()) {
                    throw new ServiceException("声音转换格式无效，请重新上传");
                }
                byte[] pcm = audio.readAllBytes();
                long samples = pcm.length / 2L;
                // 301 秒只用于资源保护；触及时拒绝，绝不把截断结果用于复刻。
                if (pcm.length % 2 != 0 || samples < 10L * SAMPLE_RATE || samples > (long) MAX_DURATION_SECONDS * SAMPLE_RATE) {
                    throw new ServiceException("声音真实时长必须为 10–300 秒；过长素材请先剪辑后重新上传");
                }
                int max = 0;
                for (int i = 0; i + 1 < pcm.length; i += 2) {
                    int sample = (short) ((pcm[i] & 0xff) | (pcm[i + 1] << 8));
                    max = Math.max(max, Math.abs(sample));
                }
                if (max < 32) throw new ServiceException("素材静音或几乎无声，请重新录制清晰的人声");
                return new Prepared(wav, "audio/wav", samples * 1000 / SAMPLE_RATE);
            }
        } catch (ServiceException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new ServiceException("声音素材无法解码，请重新上传 WAV、MP3 或可播放的视频");
        } finally {
            clean(input);
            clean(output);
            slots.release();
        }
    }

    private List<String> decodeCommand(Path input, List<String> inputOptions) {
        List<String> command = new ArrayList<>(List.of(ffmpeg, "-v", "error", "-nostdin", "-xerror",
            "-threads", "1", "-filter_threads", "1", "-err_detect", "explode"));
        command.addAll(inputOptions);
        command.addAll(List.of("-i", input.toString()));
        return command;
    }

    private void verifyTimelineDuration(Path input, List<String> inputOptions, boolean hasVideo) {
        List<String> decode = decodeCommand(input, inputOptions);
        decode.addAll(List.of("-nostats", "-map", "0:V?", "-map", "0:a?", "-threads", "1", "-vsync", "0"));
        if (hasVideo) decode.addAll(List.of("-enc_time_base:v", "-1"));
        decode.addAll(List.of("-f", "framecrc", "pipe:1"));
        if (inspector.decodedDuration(decode) > MAX_DURATION_SECONDS) throw tooLong();
    }

    private static double seconds(JsonNode value) {
        try {
            double duration = Double.parseDouble(value.asText());
            return Double.isFinite(duration) && duration > 0 ? duration : 0;
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static ServiceException tooLong() {
        return new ServiceException("源素材超过 5 分钟，请先剪辑到 10–300 秒后重新上传；以实际音视频时间轴为准，导出请留少量余量");
    }

    private static void clean(Path path) {
        if (path == null) return;
        try { Files.deleteIfExists(path); } catch (java.io.IOException ignored) { path.toFile().deleteOnExit(); }
    }
}
