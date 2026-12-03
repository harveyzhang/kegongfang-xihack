package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.biz.domain.KgfMediaAsset;
import org.dromara.kgf.biz.support.CourseJson;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

@Tag("dev")
class VoiceCloneAudioPreparerTest {
    @TempDir
    Path temporary;

    private final TrackingInspector inspector = new TrackingInspector(10);
    private final VoiceCloneAudioPreparer preparer = preparer(inspector);

    @Test
    void preparesRealDecodedPcmInsteadOfTrustingDeclaredDuration() throws Exception {
        KgfMediaAsset asset = source();
        asset.setDurationSeconds(1L);
        var result = preparer.prepare(asset, wav(10, false));
        assertEquals("audio/wav", result.contentType());
        assertEquals(10_000, result.durationMillis());
        assertTrue(result.bytes().length > 320_000);
        assertPcm(result);
        inspector.assertCleaned();
    }

    @Test
    void rejectsTooShortSilentBrokenOrOverlongSources() {
        assertThrows(ServiceException.class, () -> preparer.prepare(source(), wav(9, false)));
        assertThrows(ServiceException.class, () -> preparer.prepare(source(), wav(10, true)));
        assertThrows(ServiceException.class, () -> preparer.prepare(source(), new byte[]{1, 2, 3}));
        assertThrows(ServiceException.class, () -> preparer.prepare(source(), wav(301, false)));
        inspector.assertCleaned();
    }

    @Test
    void acceptsExactlyFiveMinutesAndDoesNotTrustLongDeclaredDurationForShortAudio() {
        assertEquals(300_000, preparer.prepare(source(), wav(300, false)).durationMillis());
        KgfMediaAsset shortAudio = source();
        shortAudio.setDurationSeconds(300L);
        assertThrows(ServiceException.class, () -> preparer.prepare(shortAudio, wav(9, false)));
        inspector.assertCleaned();
    }

    @ParameterizedTest
    @CsvSource({"mp3,audio/mpeg", "m4a,audio/mp4", "webm,audio/webm"})
    void convertsRealCompressedStereoAudioToMonoPcm(String extension, String contentType) throws Exception {
        Path clip = generate("voice." + extension, List.of("-f", "lavfi", "-i",
            "sine=frequency=440:sample_rate=48000:duration=12", "-ac", "2"),
            "webm".equals(extension) ? List.of("-c:a", "libopus", "-live", "1") : List.of());
        var prepared = preparer.prepare(source(contentType), Files.readAllBytes(clip));
        assertTrue(prepared.durationMillis() >= 11_900 && prepared.durationMillis() <= 12_100);
        assertPcm(prepared);
        inspector.assertCleaned();
    }

    @ParameterizedTest
    @CsvSource({"mp4,video/mp4", "webm,video/webm"})
    void extractsRealVideoAudioTrack(String extension, String contentType) throws Exception {
        Path clip = video(extension, 12, true);
        var prepared = preparer.prepare(source(contentType), Files.readAllBytes(clip));
        assertTrue(prepared.durationMillis() >= 11_900 && prepared.durationMillis() <= 12_100);
        assertPcm(prepared);
        inspector.assertCleaned();
    }

    @Test
    void rejectsPictureOnlyVideo() throws Exception {
        Path clip = video("mp4", 12, false);
        ServiceException failure = assertThrows(ServiceException.class,
            () -> preparer.prepare(source("video/mp4"), Files.readAllBytes(clip)));
        assertTrue(failure.getMessage().contains("音轨"));
        inspector.assertCleaned();
    }

    @Test
    void acceptsExactlyAlignedFiveMinuteAudioAndVideoTracks() throws Exception {
        Path clip = generate("aligned-limit.mp4", List.of("-f", "lavfi", "-i",
            "color=black:size=32x32:rate=1:duration=300", "-f", "lavfi", "-i",
            "sine=frequency=440:sample_rate=16000:duration=300"),
            List.of("-c:v", "mpeg4", "-c:a", "alac"));
        var prepared = preparer.prepare(source("video/mp4"), Files.readAllBytes(clip));
        assertEquals(300_000, prepared.durationMillis());
        inspector.assertCleaned();
    }

    @Test
    void rejectsNominalFiveMinuteTracksWhenTheirOffsetExtendsTheActualTimeline() throws Exception {
        Path clip = generate("offset-limit.webm", List.of("-f", "lavfi", "-i",
            "color=black:size=32x32:rate=1:duration=300", "-f", "lavfi", "-i",
            "sine=frequency=440:sample_rate=16000:duration=300"),
            // 明确加入 2 毫秒轨道偏移，不依赖不同 FFmpeg 版本偶然产生的编解码偏移。
            List.of("-vf", "settb=1/1000,setpts=PTS+2", "-vsync", "0", "-enc_time_base:v", "1/1000",
                "-c:v", "libvpx", "-deadline", "realtime", "-c:a", "libopus", "-live", "1"));
        ServiceException failure = assertThrows(ServiceException.class,
            () -> preparer.prepare(source("video/webm"), Files.readAllBytes(clip)));
        assertTrue(failure.getMessage().contains("实际音视频时间轴"));
        inspector.assertCleaned();
    }

    @Test
    void rejectsVideoThatExceedsFiveMinutesByOneMillisecond() throws Exception {
        Path clip = generate("millisecond-limit.mp4", List.of("-f", "lavfi", "-i",
            "color=black:size=32x32:rate=1:duration=2", "-f", "lavfi", "-i",
            "sine=frequency=440:sample_rate=16000:duration=12"),
            List.of("-vf", "settb=1/1000,setpts=N*299001", "-vsync", "0", "-enc_time_base:v", "1/1000",
                "-c:v", "mpeg4", "-c:a", "alac"));
        var probe = CourseJson.mapper().readTree(inspector.run(List.of("ffprobe", "-v", "error",
            "-select_streams", "v:0", "-show_packets", "-show_entries", "packet=pts_time,duration_time",
            "-of", "json", clip.toString())));
        var last = probe.path("packets").get(1);
        assertEquals(300.001, last.path("pts_time").asDouble() + last.path("duration_time").asDouble(), 0.0000001);
        ServiceException failure = assertThrows(ServiceException.class,
            () -> preparer.prepare(source("video/mp4"), Files.readAllBytes(clip)));
        assertTrue(failure.getMessage().contains("剪辑"));
        inspector.assertCleaned();
    }

    @Test
    void rejectsLateVideoThatExtendsPastFiveMinutesOnTheSharedAudioVideoTimeline() throws Exception {
        Path clip = generate("late-video.webm", List.of("-f", "lavfi", "-i",
            "color=black:size=32x32:rate=1:duration=1", "-f", "lavfi", "-i",
            "sine=frequency=440:sample_rate=16000:duration=12"),
            List.of("-vf", "setpts=PTS+300/TB", "-vsync", "0", "-c:v", "libvpx", "-deadline", "realtime",
                "-c:a", "libopus", "-live", "1"));
        ServiceException failure = assertThrows(ServiceException.class,
            () -> preparer.prepare(source("video/webm"), Files.readAllBytes(clip)));
        assertTrue(failure.getMessage().contains("剪辑"));
        inspector.assertCleaned();
    }

    @Test
    void rejectsSparseVideoTailBeyondTheValidationCutoff() throws Exception {
        Path clip = generate("sparse-video.webm", List.of("-f", "lavfi", "-i",
            "color=black:size=32x32:rate=1:duration=2", "-f", "lavfi", "-i",
            "sine=frequency=440:sample_rate=16000:duration=12"),
            List.of("-vf", "setpts=N*301/TB", "-vsync", "0", "-c:v", "libvpx", "-deadline", "realtime",
                "-c:a", "libopus", "-live", "1"));
        ServiceException failure = assertThrows(ServiceException.class,
            () -> preparer.prepare(source("video/webm"), Files.readAllBytes(clip)));
        assertTrue(failure.getMessage().contains("剪辑"));
        inspector.assertCleaned();
    }

    @Test
    void rejectsAudioTimelineGapsEvenWhenDecodedPcmHasOnlyTwelveSecondsOfSamples() throws Exception {
        Path clip = generate("gapped-audio.webm", List.of("-f", "lavfi", "-i",
            "sine=frequency=440:sample_rate=16000:duration=12"),
            List.of("-af", "asetpts=PTS*30", "-c:a", "libopus", "-live", "1"));
        ServiceException failure = assertThrows(ServiceException.class,
            () -> preparer.prepare(source("audio/webm"), Files.readAllBytes(clip)));
        assertTrue(failure.getMessage().contains("剪辑"));
        inspector.assertCleaned();
    }

    @Test
    void rejectsVideoPastFiveMinutesEvenWhenOnlyItsFirstTenSecondsHaveAudioAndDurationIsMissing() throws Exception {
        Path clip = generate("long-live.webm", List.of("-f", "lavfi", "-i",
            "color=black:size=32x32:rate=1:duration=301", "-f", "lavfi", "-i",
            "sine=frequency=440:sample_rate=16000:duration=10"),
            List.of("-c:v", "libvpx", "-deadline", "realtime", "-c:a", "libopus", "-live", "1"));
        String probe = inspector.run(List.of("ffprobe", "-v", "error", "-show_entries",
            "format=duration:stream=duration", "-of", "json", clip.toString()));
        var metadata = CourseJson.mapper().readTree(probe);
        assertTrue(metadata.path("format").path("duration").isMissingNode());
        for (var stream : metadata.path("streams")) assertTrue(stream.path("duration").isMissingNode());
        KgfMediaAsset asset = source("video/webm");
        asset.setDurationSeconds(10L);
        ServiceException failure = assertThrows(ServiceException.class,
            () -> preparer.prepare(asset, Files.readAllBytes(clip)));
        assertTrue(failure.getMessage().contains("剪辑"));
        inspector.assertCleaned();
    }

    @Test
    void rejectsStreamingAudioPastFiveMinutesWithoutContainerDuration() throws Exception {
        Path clip = generate("long-audio.webm", List.of("-f", "lavfi", "-i",
            "sine=frequency=440:sample_rate=16000:duration=301"),
            List.of("-c:a", "libopus", "-live", "1"));
        ServiceException failure = assertThrows(ServiceException.class,
            () -> preparer.prepare(source("audio/webm"), Files.readAllBytes(clip)));
        assertTrue(failure.getMessage().contains("剪辑"));
        inspector.assertCleaned();
    }

    @Test
    void rejectsMultipleAudioTracksInsteadOfSilentlyChoosingOne() throws Exception {
        Path clip = generate("multiple-audio.webm", List.of("-f", "lavfi", "-i",
            "sine=frequency=440:sample_rate=16000:duration=12", "-f", "lavfi", "-i",
            "sine=frequency=880:sample_rate=16000:duration=12"),
            List.of("-map", "0:a", "-map", "1:a", "-c:a", "libopus", "-live", "1"));
        ServiceException failure = assertThrows(ServiceException.class,
            () -> preparer.prepare(source("audio/webm"), Files.readAllBytes(clip)));
        assertTrue(failure.getMessage().contains("多个音轨"));
        inspector.assertCleaned();
    }

    @Test
    void rejectsMultipleVideoTracksInsteadOfTrustingTheShortestTrack() throws Exception {
        Path clip = generate("multiple-video.webm", List.of("-f", "lavfi", "-i",
            "color=black:size=32x32:rate=1:duration=12", "-f", "lavfi", "-i",
            "color=white:size=32x32:rate=1:duration=12", "-f", "lavfi", "-i",
            "sine=frequency=440:sample_rate=16000:duration=12"),
            List.of("-map", "0:v", "-map", "1:v", "-map", "2:a", "-c:v", "libvpx",
                "-deadline", "realtime", "-c:a", "libopus", "-live", "1"));
        ServiceException failure = assertThrows(ServiceException.class,
            () -> preparer.prepare(source("video/webm"), Files.readAllBytes(clip)));
        assertTrue(failure.getMessage().contains("多个视频轨"));
        inspector.assertCleaned();
    }

    @Test
    void rejectsDamagedPcmInsteadOfAcceptingPartiallyDecodedSound() {
        byte[] damaged = wav(12, false);
        damaged = java.util.Arrays.copyOf(damaged, damaged.length - 10_000);
        byte[] sourceBytes = damaged;
        assertThrows(ServiceException.class, () -> preparer.prepare(source(), sourceBytes));
        inspector.assertCleaned();
    }

    @Test
    void rejectsInvalidSourceAndOversizedRawBeforeStartingProcesses() {
        KgfMediaInspector unused = mock(KgfMediaInspector.class);
        VoiceCloneAudioPreparer guarded = preparer(unused);
        assertThrows(ServiceException.class, () -> guarded.prepare(null, wav(10, false)));
        assertThrows(ServiceException.class, () -> guarded.prepare(source("image/png"), new byte[]{1}));
        assertThrows(ServiceException.class, () -> guarded.prepare(source("audio/unknown"), new byte[]{1}));
        assertThrows(ServiceException.class, () -> guarded.prepare(source(), null));
        assertThrows(ServiceException.class, () -> guarded.prepare(source(), new byte[0]));
        assertThrows(ServiceException.class, () -> guarded.prepare(source(), new byte[100 * 1024 * 1024 + 1]));
        verifyNoInteractions(unused);
    }

    @Test
    void oversizedConvertedFileIsRejectedBeforeReadingAndCleaned() {
        TrackingInspector oversized = new TrackingInspector(10) {
            @Override
            String run(List<String> command) {
                if (!command.contains("-i")) return super.run(command);
                recordPaths(command);
                try (var output = FileChannel.open(Path.of(command.getLast()), StandardOpenOption.WRITE)) {
                    output.position(20_000_000);
                    output.write(ByteBuffer.wrap(new byte[]{0}));
                    return "";
                } catch (IOException failure) {
                    throw new AssertionError(failure);
                }
            }
        };
        ServiceException failure = assertThrows(ServiceException.class,
            () -> preparer(oversized).prepare(source(), wav(10, false)));
        assertTrue(failure.getMessage().contains("20 MB"));
        oversized.assertCleaned();
    }

    @Test
    void actualFfmpegTimeoutRejectsAndCleansBothTemporaryFiles() {
        TrackingInspector slow = new TrackingInspector(1) {
            @Override
            String run(List<String> command) {
                if (!command.contains("-i")) return super.run(command);
                var delayed = new ArrayList<>(command);
                delayed.add(delayed.indexOf("-i"), "-re");
                return super.run(delayed);
            }
        };
        ServiceException failure = assertThrows(ServiceException.class,
            () -> preparer(slow).prepare(source(), wav(10, false)));
        assertTrue(failure.getMessage().contains("超时"));
        slow.assertCleaned();
    }

    @Test
    void availabilityAndPreparationShareOneProcessSlotAndReleaseIt() throws Exception {
        KgfMediaInspector blocking = mock(KgfMediaInspector.class);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        when(blocking.run(anyList())).thenAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                started.countDown();
                assertTrue(release.await(5, TimeUnit.SECONDS));
            }
            return "version";
        });
        VoiceCloneAudioPreparer guarded = preparer(blocking);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var checking = executor.submit(guarded::available);
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS));
                assertFalse(guarded.available());
                ServiceException failure = assertThrows(ServiceException.class,
                    () -> guarded.prepare(source(), wav(10, false)));
                assertTrue(failure.getMessage().contains("稍后重试"));
                assertEquals(503, failure.getCode());
                assertEquals(1, calls.get());
            } finally {
                release.countDown();
            }
            assertTrue(checking.get(5, TimeUnit.SECONDS));
        }
        assertTrue(guarded.available());
        verify(blocking, times(2)).run(List.of("ffprobe", "-version"));
        verify(blocking, times(2)).run(List.of("ffmpeg", "-version"));
        verifyNoMoreInteractions(blocking);
    }

    @Test
    void missingToolsAreAnAvailabilityFailure() {
        var missing = new VoiceCloneAudioPreparer(new KgfMediaInspector("missing-kgf-tool", "missing-kgf-tool", 1),
            "missing-kgf-tool", "missing-kgf-tool");
        assertFalse(missing.available());
        assertFalse(missing.available());
    }

    private Path video(String extension, int seconds, boolean audio) throws IOException {
        var inputs = new ArrayList<>(List.of("-f", "lavfi", "-i",
            "color=black:size=32x32:rate=2:duration=" + seconds));
        if (audio) inputs.addAll(List.of("-f", "lavfi", "-i",
            "sine=frequency=440:sample_rate=48000:duration=" + seconds));
        List<String> encoding = "webm".equals(extension)
            ? List.of("-c:v", "libvpx", "-deadline", "realtime", "-c:a", "libopus", "-live", "1")
            : List.of("-c:v", "mpeg4", "-c:a", "aac");
        return generate("video." + extension, inputs, encoding);
    }

    private Path generate(String name, List<String> inputs, List<String> encoding) throws IOException {
        Path clip = temporary.resolve(name);
        var command = new ArrayList<>(List.of("ffmpeg", "-v", "error", "-nostdin", "-threads", "1",
            "-filter_threads", "1"));
        command.addAll(inputs);
        command.addAll(encoding);
        command.addAll(List.of("-threads", "1", "-y", clip.toString()));
        new KgfMediaInspector("ffprobe", "ffmpeg", 20).run(command);
        assertTrue(Files.size(clip) > 0);
        return clip;
    }

    private static void assertPcm(VoiceCloneAudioPreparer.Prepared prepared) throws Exception {
        try (var audio = AudioSystem.getAudioInputStream(new ByteArrayInputStream(prepared.bytes()))) {
            var format = audio.getFormat();
            assertEquals(AudioFormat.Encoding.PCM_SIGNED, format.getEncoding());
            assertEquals(16_000, format.getSampleRate());
            assertEquals(16, format.getSampleSizeInBits());
            assertEquals(1, format.getChannels());
            assertFalse(format.isBigEndian());
            assertEquals(prepared.durationMillis(), audio.getFrameLength() * 1000 / 16_000);
        }
    }

    private static VoiceCloneAudioPreparer preparer(KgfMediaInspector processRunner) {
        return new VoiceCloneAudioPreparer(processRunner, "ffprobe", "ffmpeg");
    }

    private static KgfMediaAsset source() {
        return source("audio/wav");
    }

    private static KgfMediaAsset source(String contentType) {
        KgfMediaAsset asset = new KgfMediaAsset();
        asset.setKind(contentType.startsWith("audio/") ? "voice" : "avatar");
        asset.setContentType(contentType);
        return asset;
    }

    static byte[] wav(int seconds, boolean silent) {
        int samples = seconds * 16_000;
        ByteBuffer out = ByteBuffer.allocate(44 + samples * 2).order(ByteOrder.LITTLE_ENDIAN);
        out.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + samples * 2)
            .put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16)
            .putShort((short) 1).putShort((short) 1).putInt(16_000).putInt(32_000).putShort((short) 2)
            .putShort((short) 16).put("data".getBytes(StandardCharsets.US_ASCII)).putInt(samples * 2);
        for (int i = 0; i < samples; i++) out.putShort(silent ? 0 : (short) (8000 * Math.sin(i * Math.PI / 20)));
        return out.array();
    }

    private static class TrackingInspector extends KgfMediaInspector {
        private final List<Path> temporaryFiles = new ArrayList<>();

        TrackingInspector(long timeoutSeconds) {
            super("ffprobe", "ffmpeg", timeoutSeconds);
        }

        @Override
        String run(List<String> command) {
            recordPaths(command);
            return super.run(command);
        }

        void recordPaths(List<String> command) {
            for (String argument : command) {
                if (argument.contains("kgf-voice-source-") || argument.contains("kgf-voice-prepared-")) {
                    temporaryFiles.add(Path.of(argument));
                }
            }
        }

        void assertCleaned() {
            assertFalse(temporaryFiles.isEmpty());
            for (Path file : temporaryFiles) assertFalse(Files.exists(file), "临时素材未清理: " + file);
        }
    }
}
