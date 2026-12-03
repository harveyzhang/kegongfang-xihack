package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** 真实 FFmpeg 合成的纯音/色块样本；缺失本地工具会失败，不跳过或伪造绿色。 */
@Tag("dev")
class MediaInspectorTest {
    private static final String FFMPEG = System.getProperty("kgf.test.ffmpeg", "ffmpeg");
    private static final String FFPROBE = System.getProperty("kgf.test.ffprobe", "ffprobe");
    @TempDir
    Path directory;

    @BeforeAll
    static void toolsAreRequired() throws Exception {
        run(List.of(FFMPEG, "-version"));
        run(List.of(FFPROBE, "-version"));
    }

    @Test
    void decodesSupportedAudioVideoAndImagesAndUsesActualDuration() throws Exception {
        KgfMediaInspector inspector = new KgfMediaInspector(FFPROBE, FFMPEG, 10);
        for (String[] audio : List.of(new String[]{"wav", "audio/wav"}, new String[]{"mp3", "audio/mpeg"},
            new String[]{"ogg", "audio/ogg"}, new String[]{"webm", "audio/webm"}, new String[]{"m4a", "audio/mp4"})) {
            Path file = fixture(audio[0], false, false);
            var result = inspector.inspect("voice", audio[1], Files.readAllBytes(file));
            assertTrue(result.durationSeconds() >= 1 && result.durationSeconds() <= 2, audio[1]);
        }
        for (String[] video : List.of(new String[]{"mp4", "video/mp4"}, new String[]{"webm", "video/webm"},
            new String[]{"mov", "video/quicktime"})) {
            var result = inspector.inspect("avatar", video[1], Files.readAllBytes(fixture(video[0], true, false)));
            assertEquals(1L, result.durationSeconds(), video[1]);
        }
        for (String[] picture : List.of(new String[]{"jpg", "image/jpeg"}, new String[]{"png", "image/png"},
            new String[]{"webp", "image/webp"})) {
            var result = inspector.inspect("avatar", picture[1], Files.readAllBytes(fixture(picture[0], true, true)));
            assertNull(result.durationSeconds(), picture[1]);
        }
    }

    @Test
    void rejectsTruncatedImagesAndFalseAudioMimeInsteadOfTrustingMagicBytes() throws Exception {
        KgfMediaInspector inspector = new KgfMediaInspector(FFPROBE, FFMPEG, 10);
        assertThrows(ServiceException.class, () -> inspector.inspect("avatar", "image/png",
            new byte[]{(byte) 0x89, 'P', 'N', 'G', 0, 0, 0, 0}));
        byte[] video = Files.readAllBytes(fixture("mp4", true, false));
        assertThrows(ServiceException.class, () -> inspector.inspect("voice", "audio/mp4", video));
        assertThrows(ServiceException.class, () -> inspector.inspect("voice", "audio/mpeg", "ID3garbage".getBytes()));
    }

    @Test
    void missingExecutableIsAnExplicitFailure() {
        KgfMediaInspector inspector = new KgfMediaInspector(directory.resolve("missing-ffprobe").toString(), FFMPEG, 1);
        ServiceException error = assertThrows(ServiceException.class,
            () -> inspector.inspect("voice", "audio/mpeg", "ID3garbage".getBytes()));
        assertTrue(error.getMessage().contains("工具"));
    }

    @Test
    void liveWebmWithoutDeclaredDurationUsesDecodedAudioAndVideoTime() throws Exception {
        KgfMediaInspector inspector = new KgfMediaInspector(FFPROBE, FFMPEG, 10);
        assertEquals(1L, inspector.inspect("voice", "audio/webm", liveWebm(false, 1)).durationSeconds());
        assertEquals(1L, inspector.inspect("avatar", "video/webm", liveWebm(true, 1)).durationSeconds());
    }

    @Test
    void preservesSubFrameVideoTimestampsInsteadOfRoundingThemToTheFrameRate() throws Exception {
        Path clip = directory.resolve("millisecond-tail.webm");
        run(List.of(FFMPEG, "-v", "error", "-nostdin", "-f", "lavfi", "-i",
            "color=black:size=32x32:rate=1:duration=2", "-vf", "settb=1/1000,setpts=N",
            "-vsync", "0", "-enc_time_base:v", "1/1000", "-c:v", "libvpx", "-deadline", "realtime",
            "-live", "1", clip.toString()));
        // 两个 1 秒帧从 0 和 0.001 秒开始，共同时轴为 1.001 秒，向上取整应为 2。
        var inspector = new KgfMediaInspector(FFPROBE, FFMPEG, 10);
        assertEquals(2L, inspector.inspect("avatar", "video/webm", Files.readAllBytes(clip)).durationSeconds());
    }

    @Test
    void decodedDurationLimitCannotBeBypassedByMissingOrForgedContainerDuration() throws Exception {
        byte[] longAudio = liveWebm(false, 602);
        KgfMediaInspector inspector = new KgfMediaInspector(FFPROBE, FFMPEG, 10);
        assertThrows(ServiceException.class, () -> inspector.inspect("voice", "audio/webm", longAudio));
        Path probe = executable("short-duration-probe",
            "print('{\"format\":{\"duration\":\"1\"},\"streams\":[{\"codec_type\":\"audio\",\"channels\":1,\"sample_rate\":8000}]}')\n");
        KgfMediaInspector forged = new KgfMediaInspector(probe.toString(), FFMPEG, 10);
        assertThrows(ServiceException.class, () -> forged.inspect("voice", "audio/webm", longAudio));
    }

    @Test
    void rejectsSparseVideoTailBeyondTheTenMinuteLimitEvenWithShortAudio() throws Exception {
        Path clip = directory.resolve("sparse-tail.webm");
        run(List.of(FFMPEG, "-v", "error", "-nostdin", "-f", "lavfi", "-i",
            "color=black:size=32x32:rate=1:duration=2", "-f", "lavfi", "-i",
            "sine=frequency=440:sample_rate=16000:duration=12", "-vf", "setpts=N*601/TB", "-vsync", "0",
            "-c:v", "libvpx", "-deadline", "realtime", "-c:a", "libopus", "-live", "1", clip.toString()));
        var inspector = new KgfMediaInspector(FFPROBE, FFMPEG, 10);
        assertThrows(ServiceException.class, () -> inspector.inspect("avatar", "video/webm", Files.readAllBytes(clip)));
    }

    @Test
    void attachedAlbumCoversDoNotTurnMp3OrM4aIntoVideoAssets() throws Exception {
        KgfMediaInspector inspector = new KgfMediaInspector(FFPROBE, FFMPEG, 10);
        Path cover = fixture("jpg", true, true);
        for (String[] format : List.of(new String[]{"mp3", "audio/mpeg"}, new String[]{"m4a", "audio/mp4"})) {
            Path source = fixture(format[0], false, false);
            Path music = directory.resolve("covered." + format[0]);
            run(List.of(FFMPEG, "-v", "error", "-nostdin", "-i", source.toString(), "-i", cover.toString(),
                "-map", "0:a", "-map", "1:v", "-c", "copy", "-disposition:v:0", "attached_pic", music.toString()));
            var result = inspector.inspect("voice", format[1], Files.readAllBytes(music));
            assertTrue(result.durationSeconds() >= 1 && result.durationSeconds() <= 2);
        }
    }

    private byte[] liveWebm(boolean video, int seconds) throws Exception {
        Path target = directory.resolve((video ? "live-video" : "live-audio") + seconds + ".webm");
        run(List.of(FFMPEG, "-v", "error", "-nostdin", "-f", "lavfi", "-i",
            video ? "color=c=blue:s=32x32:r=5" : "anullsrc=r=8000:cl=mono", "-t", String.valueOf(seconds),
            video ? "-c:v" : "-c:a", video ? "libvpx" : "libopus", "-f", "webm", "-live", "1", target.toString()));
        return Files.readAllBytes(target);
    }

    @Test
    void slowToolIsKilledAndOutputCannotGrowWithoutBound() throws Exception {
        Path slow = executable("slow", "import time\ntime.sleep(10)\n");
        long start = System.nanoTime();
        ServiceException timeout = assertThrows(ServiceException.class,
            () -> new KgfMediaInspector(slow.toString(), FFMPEG, 1)
                .inspect("voice", "audio/mpeg", "ID3".getBytes()));
        assertTrue(timeout.getMessage().contains("超时"));
        assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start) < 4);
        Path noisy = executable("noisy", "import sys\nsys.stdout.write('x' * 100000)\nsys.stdout.flush()\n");
        ServiceException limit = assertThrows(ServiceException.class,
            () -> new KgfMediaInspector(noisy.toString(), FFMPEG, 2)
                .inspect("voice", "audio/mpeg", "ID3".getBytes()));
        assertTrue(limit.getMessage().contains("输出"));
    }

    private Path executable(String name, String body) throws Exception {
        Path file = directory.resolve(name);
        Files.writeString(file, "#!/usr/bin/env python3\n" + body);
        Files.setPosixFilePermissions(file, java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
        return file;
    }

    private Path fixture(String suffix, boolean video, boolean picture) throws Exception {
        Path target = directory.resolve("synthetic-" + (video ? "visual" : "audio") + "." + suffix);
        if (suffix.equals("webp")) {
            // 2×2 蓝色图片，由 FFmpeg 色块 + cwebp -lossless 生成；运行时仍需真实 FFmpeg 解码。
            Files.write(target, java.util.Base64.getDecoder().decode("UklGRhwAAABXRUJQVlA4TA8AAAAvAUAAAAcQ0f7+ByKi/wEA"));
            return target;
        }
        List<String> command = new ArrayList<>(List.of(FFMPEG, "-v", "error", "-nostdin", "-y", "-threads", "1",
            "-f", "lavfi", "-i", video ? "color=c=blue:s=32x32:r=5" : "sine=frequency=440:sample_rate=8000"));
        command.addAll(picture ? List.of("-frames:v", "1") : List.of("-t", "1"));
        if (suffix.equals("webm") && !video) command.addAll(List.of("-c:a", "libopus"));
        command.add(target.toString());
        run(command);
        return target;
    }

    private static void run(List<String> command) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        if (!process.waitFor(20, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            fail("本地测试媒体工具超时");
        }
        assertEquals(0, process.exitValue(), new String(process.getInputStream().readAllBytes()));
    }
}
