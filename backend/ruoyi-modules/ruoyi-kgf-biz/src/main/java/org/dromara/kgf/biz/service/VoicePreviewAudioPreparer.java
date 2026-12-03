package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Semaphore;

/** 将供应商试听字节实际裁为最多 8 秒；短音频保持原长，不补静音或再次请求 TTS。 */
@Component
public class VoicePreviewAudioPreparer {
    private static final int SAMPLE_RATE = 32_000;
    private static final int MAX_SECONDS = 8;
    private static final int MAX_INPUT_BYTES = 20_000_000;
    private static final int MAX_OUTPUT_BYTES = 1_000_000;
    private static final Map<String, String> CONTENT_TYPES = Map.of(
        "mp3", "audio/mpeg", "wav", "audio/wav", "m4a", "audio/mp4", "mp4", "audio/mp4");

    private final KgfMediaInspector inspector;
    private final String ffmpeg;
    private final Semaphore slots = new Semaphore(2);

    public VoicePreviewAudioPreparer(KgfMediaInspector inspector,
                                    @Value("${kgf.media-inspection.ffmpeg-path:ffmpeg}") String ffmpeg) {
        this.inspector = inspector;
        this.ffmpeg = ffmpeg;
    }

    public record Clip(byte[] bytes, String format, long durationMs) { }

    public Clip prepare(byte[] audio, String format) {
        if (audio == null || audio.length == 0 || audio.length > MAX_INPUT_BYTES) {
            throw new ServiceException("试听音频为空或超过 20 MB");
        }
        String contentType = CONTENT_TYPES.get(format == null ? "" : format.trim().toLowerCase(Locale.ROOT));
        if (contentType == null) throw new ServiceException("试听音频只支持 MP3、WAV、M4A 或 MP4");
        List<String> inputOptions = KgfMediaInspector.inputOptionsFor(contentType);
        if (!slots.tryAcquire()) throw new ServiceException("试听音频正在处理中，请稍后重试");
        Path input = null;
        Path output = null;
        try {
            input = Files.createTempFile("kgf-voice-preview-source-", ".media");
            Files.write(input, audio);
            // 先完整解码，保证第 8 秒之后的损坏不会被试听截断掩盖；进程由 inspector 限时。
            List<String> validate = decodeCommand(input, inputOptions);
            validate.addAll(List.of("-f", "null", "pipe:1"));
            inspector.run(validate);

            output = Files.createTempFile("kgf-voice-preview-clip-", ".wav");
            List<String> clip = decodeCommand(input, inputOptions);
            clip.addAll(List.of("-t", Integer.toString(MAX_SECONDS), "-ac", "1", "-ar", Integer.toString(SAMPLE_RATE),
                "-c:a", "pcm_s16le", "-fs", Integer.toString(MAX_OUTPUT_BYTES), "-f", "wav", "-y", output.toString()));
            inspector.run(clip);
            if (Files.size(output) > MAX_OUTPUT_BYTES) throw new ServiceException("试听音频转换结果超过 1 MB");
            byte[] wav = Files.readAllBytes(output);
            try (var decoded = AudioSystem.getAudioInputStream(new ByteArrayInputStream(wav))) {
                AudioFormat pcmFormat = decoded.getFormat();
                if (!AudioFormat.Encoding.PCM_SIGNED.equals(pcmFormat.getEncoding())
                    || pcmFormat.getChannels() != 1 || pcmFormat.getSampleRate() != SAMPLE_RATE
                    || pcmFormat.getSampleSizeInBits() != 16 || pcmFormat.getFrameSize() != 2 || pcmFormat.isBigEndian()) {
                    throw new ServiceException("试听音频转换格式无效");
                }
                byte[] pcm = decoded.readAllBytes();
                long samples = pcm.length / 2L;
                if (pcm.length % 2 != 0 || samples == 0 || samples > (long) SAMPLE_RATE * MAX_SECONDS) {
                    throw new ServiceException("试听音频为空或真实时长超过 8 秒");
                }
                return new Clip(wav, "wav", (samples * 1000 + SAMPLE_RATE - 1) / SAMPLE_RATE);
            }
        } catch (ServiceException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new ServiceException("试听音频无法完整解码或裁剪，请稍后重试");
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
        command.addAll(List.of("-i", input.toString(), "-map", "0:a:0", "-vn", "-sn", "-dn", "-threads", "1"));
        return command;
    }

    private static void clean(Path file) {
        if (file == null) return;
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            file.toFile().deleteOnExit();
        }
    }
}
