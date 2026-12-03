package org.dromara.kgf.biz.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.biz.support.CourseJson;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** 本地媒体探测与完整解码；不执行 shell、不访问网络、不采用客户端时长。 */
@Component
public class KgfMediaInspector {
    private static final int MAX_OUTPUT_BYTES = 64 * 1024;
    /** 逐包时间摘要仍有硬上限；原媒体不输出到内存。约可容纳 10 分钟的常见帧率视频。 */
    private static final int MAX_TIMING_OUTPUT_BYTES = 4 * 1024 * 1024;
    private static final long MAX_INPUT_BYTES = 100L * 1024 * 1024;
    private static final Map<String, String> DEMUXERS = Map.ofEntries(
        Map.entry("image/jpeg", "jpeg_pipe"), Map.entry("image/png", "png_pipe"), Map.entry("image/webp", "webp_pipe"),
        Map.entry("audio/wav", "wav"), Map.entry("audio/x-wav", "wav"), Map.entry("audio/mpeg", "mp3"),
        Map.entry("audio/ogg", "ogg"), Map.entry("audio/webm", "matroska"), Map.entry("audio/mp4", "mov"),
        Map.entry("video/mp4", "mov"), Map.entry("video/quicktime", "mov"), Map.entry("video/webm", "matroska"));

    private final String ffprobe;
    private final String ffmpeg;
    private final long timeoutSeconds;
    private final Semaphore slots = new Semaphore(2);

    public KgfMediaInspector(@Value("${kgf.media-inspection.ffprobe-path:ffprobe}") String ffprobe,
                             @Value("${kgf.media-inspection.ffmpeg-path:ffmpeg}") String ffmpeg,
                             @Value("${kgf.media-inspection.timeout-seconds:30}") long timeoutSeconds) {
        this.ffprobe = ffprobe;
        this.ffmpeg = ffmpeg;
        this.timeoutSeconds = Math.max(1, Math.min(120, timeoutSeconds));
    }

    public record Inspection(Long durationSeconds) { }

    public Inspection inspect(String kind, String contentType, byte[] bytes) {
        String demuxer = DEMUXERS.get(contentType);
        boolean picture = contentType != null && contentType.startsWith("image/");
        boolean voice = "voice".equals(kind);
        if (demuxer == null || (!voice && !"avatar".equals(kind))
            || voice != contentType.startsWith("audio/")) {
            throw new ServiceException("媒体类型与真人资产类型不匹配");
        }
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_INPUT_BYTES) {
            throw new ServiceException("媒体文件为空或超过校验大小限制");
        }
        if (!slots.tryAcquire()) throw new ServiceException("媒体校验正在处理中，请稍后重试");
        Path input = null;
        try {
            input = Files.createTempFile("kgf-inspection-", ".media");
            Files.write(input, bytes);
            List<String> probe = new ArrayList<>(List.of(ffprobe, "-v", "error", "-threads", "1"));
            probe.addAll(inputOptions(demuxer));
            probe.addAll(List.of("-show_entries", "format=duration:stream=codec_type,width,height,channels,sample_rate,duration:stream_disposition=attached_pic",
                "-of", "json", input.toString()));
            JsonNode metadata = CourseJson.mapper().readTree(run(probe));
            boolean hasAudio = false;
            boolean hasVideo = false;
            double duration = number(metadata.path("format").path("duration"));
            for (JsonNode stream : metadata.path("streams")) {
                // 专辑封面不计入时长、视频流判定或图像尺寸限制。
                if ("video".equals(stream.path("codec_type").asText())
                    && stream.path("disposition").path("attached_pic").asInt() == 1) continue;
                duration = Math.max(duration, number(stream.path("duration")));
                if ("audio".equals(stream.path("codec_type").asText())) {
                    hasAudio = true;
                    if (stream.path("channels").asInt() > 8 || stream.path("sample_rate").asInt() > 192_000) {
                        throw new ServiceException("音频声道或采样率超过校验限制");
                    }
                } else if ("video".equals(stream.path("codec_type").asText())) {
                    hasVideo = true;
                    long width = stream.path("width").asLong();
                    long height = stream.path("height").asLong();
                    if (width <= 0 || height <= 0 || width > 8192 || height > 8192 || width * height > 40_000_000) {
                        throw new ServiceException("媒体尺寸无效或超过校验限制");
                    }
                }
            }
            if ((voice && (!hasAudio || hasVideo)) || (!voice && !hasVideo)) {
                throw new ServiceException("文件中没有符合资产类型的可解码媒体流");
            }
            if (!picture && duration > 600) {
                throw new ServiceException("音视频时长超过 10 分钟");
            }
            List<String> decode = new ArrayList<>(List.of(ffmpeg, "-v", "error", "-nostdin", "-xerror",
                "-nostats",
                "-threads", "1", "-filter_threads", "1", "-err_detect", "explode"));
            decode.addAll(inputOptions(demuxer));
            // 必须完整解码，不能用 -t 剪掉晚到流/尾帧。输入、超时、摘要大小和并发仍受硬限制。
            decode.addAll(List.of("-i", input.toString()));
            if (!voice) decode.addAll(List.of("-map", "0:V?"));
            decode.addAll(List.of("-map", "0:a?", "-threads", "1", "-vsync", "0"));
            // 保留源视频的时间精度；默认编码时基会按帧率舍入毫秒，掩盖越界尾帧。
            if (!voice && !picture) decode.addAll(List.of("-enc_time_base:v", "-1"));
            decode.addAll(List.of("-f", picture ? "null" : "framecrc", "pipe:1"));
            double decodedDuration = 0;
            if (picture) run(decode);
            else decodedDuration = decodedDuration(decode);
            if (!picture && (decodedDuration <= 0 || decodedDuration > 600)) {
                throw new ServiceException("无法确认真实时长，或音视频时长超过 10 分钟");
            }
            return new Inspection(picture ? null : (long) Math.ceil(decodedDuration));
        } catch (ServiceException e) {
            throw e;
        } catch (IOException e) {
            throw new ServiceException("媒体校验临时文件或解析结果无效");
        } finally {
            if (input != null) {
                try {
                    Files.deleteIfExists(input);
                } catch (IOException e) {
                    input.toFile().deleteOnExit();
                }
            }
            slots.release();
        }
    }

    private static List<String> inputOptions(String demuxer) {
        List<String> options = new ArrayList<>(List.of("-protocol_whitelist", "file,pipe", "-f", demuxer));
        if ("mov".equals(demuxer)) options.addAll(List.of("-enable_drefs", "0", "-use_absolute_path", "0"));
        return options;
    }

    static List<String> inputOptionsFor(String contentType) {
        String demuxer = DEMUXERS.get(contentType);
        if (demuxer == null) throw new ServiceException("媒体格式不受支持");
        return inputOptions(demuxer);
    }

    private static double number(JsonNode value) {
        try {
            double number = Double.parseDouble(value.asText());
            return Double.isFinite(number) && number > 0 ? number : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    double decodedDuration(List<String> command) {
        return DecodedMediaDuration.seconds(run(command, MAX_TIMING_OUTPUT_BYTES));
    }

    String run(List<String> command) {
        return run(command, MAX_OUTPUT_BYTES);
    }

    private String run(List<String> command, int maxOutputBytes) {
        Process process;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
        } catch (IOException e) {
            throw new ServiceException("媒体校验工具不可用，请配置 FFmpeg 和 ffprobe");
        }
        FutureTask<byte[]> output = new FutureTask<>(() -> {
            try (var stream = process.getInputStream(); var buffer = new ByteArrayOutputStream()) {
                byte[] chunk = new byte[4096];
                int read;
                while ((read = stream.read(chunk)) != -1) {
                    if (buffer.size() + read > maxOutputBytes) {
                        stop(process);
                        throw new IOException("output limit");
                    }
                    buffer.write(chunk, 0, read);
                }
                return buffer.toByteArray();
            }
        });
        Thread.ofVirtual().start(output);
        try {
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                throw new ServiceException("媒体校验超时，请缩短素材后重试");
            }
            byte[] bytes = output.get(1, TimeUnit.SECONDS);
            if (process.exitValue() == 75) throw new ServiceException("媒体处理资源繁忙，请稍后重试", 503);
            if (process.exitValue() != 0) throw new ServiceException("媒体文件损坏、格式不匹配或无法完整解码");
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServiceException("媒体校验已中断");
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            throw new ServiceException("媒体校验输出超过限制或读取失败");
        } finally {
            stop(process);
            output.cancel(true);
        }
    }

    private static void stop(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        if (process.isAlive()) process.destroyForcibly();
    }
}
