package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Tag("dev")
class VoicePreviewAudioPreparerTest {
    @TempDir
    Path temporary;

    private final TrackingInspector inspector = new TrackingInspector(10);
    private final VoicePreviewAudioPreparer preparer = new VoicePreviewAudioPreparer(inspector, "ffmpeg");

    @ParameterizedTest
    @ValueSource(strings = {"wav", "mp3", "m4a", "mp4"})
    void physicallyCutsTwentySecondsToEightSecondsOfNonSilentPcm(String format) throws Exception {
        byte[] input = tone(20, format);
        var clip = preparer.prepare(input, format);
        assertEquals("wav", clip.format());
        assertEquals(8_000, clip.durationMs());
        assertTrue(clip.bytes().length <= 1_000_000);
        assertPcm(clip, 256_000);
        inspector.assertCleaned();
    }

    @ParameterizedTest
    @ValueSource(strings = {"wav", "mp3"})
    void preservesTwoSecondsWithoutPaddingToFiveSeconds(String format) throws Exception {
        var clip = preparer.prepare(tone(2, format), format);
        assertEquals(2_000, clip.durationMs());
        assertPcm(clip, 64_000);
        inspector.assertCleaned();
    }

    @Test
    void rejectsDamagedAudioEvenWhenDamageIsAfterTheFirstEightSeconds() throws Exception {
        byte[] complete = tone(20, "wav");
        byte[] truncated = Arrays.copyOf(complete, complete.length - 20_000);
        assertThrows(ServiceException.class, () -> preparer.prepare(truncated, "wav"));
        assertThrows(ServiceException.class, () -> preparer.prepare(new byte[]{1, 2, 3}, "mp3"));
        inspector.assertCleaned();
    }

    @Test
    void rejectsInvalidFormatEmptyAndOversizedBytesBeforeRunningTools() {
        assertThrows(ServiceException.class, () -> preparer.prepare(null, "wav"));
        assertThrows(ServiceException.class, () -> preparer.prepare(new byte[0], "wav"));
        assertThrows(ServiceException.class, () -> preparer.prepare(new byte[20_000_001], "wav"));
        assertThrows(ServiceException.class, () -> preparer.prepare(new byte[]{1}, null));
        assertThrows(ServiceException.class, () -> preparer.prepare(new byte[]{1}, "https://audio.invalid"));
        assertThrows(ServiceException.class, () -> preparer.prepare(new byte[]{1}, "m3u8"));
        assertTrue(inspector.temporaryFiles.isEmpty());
    }

    @Test
    void missingFfmpegRejectsAndCleansSource() throws Exception {
        var missing = new VoicePreviewAudioPreparer(inspector, "missing-kgf-preview-ffmpeg");
        assertThrows(ServiceException.class, () -> missing.prepare(tone(2, "wav"), "wav"));
        inspector.assertCleaned();
    }

    @Test
    void actualDecodeTimeoutRejectsAndCleansSource() throws Exception {
        TrackingInspector slow = new TrackingInspector(1) {
            @Override
            String run(List<String> command) {
                var delayed = new ArrayList<>(command);
                delayed.add(delayed.indexOf("-i"), "-re");
                return super.run(delayed);
            }
        };
        var timed = new VoicePreviewAudioPreparer(slow, "ffmpeg");
        byte[] input = tone(2, "wav");
        ServiceException failure = assertThrows(ServiceException.class, () -> timed.prepare(input, "wav"));
        assertTrue(failure.getMessage().contains("超时"));
        slow.assertCleaned();
    }

    @Test
    void rejectsThirdConcurrentPreparationAndReleasesBothSlots() throws Exception {
        CountDownLatch started = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        TrackingInspector gated = new TrackingInspector(10) {
            @Override
            String run(List<String> command) {
                if (calls.incrementAndGet() <= 2) {
                    started.countDown();
                    try {
                        assertTrue(release.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException failure) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(failure);
                    }
                }
                return super.run(command);
            }
        };
        var bounded = new VoicePreviewAudioPreparer(gated, "ffmpeg");
        byte[] input = tone(2, "wav");
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> bounded.prepare(input, "wav"));
            var second = executor.submit(() -> bounded.prepare(input, "wav"));
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS));
                ServiceException failure = assertThrows(ServiceException.class, () -> bounded.prepare(input, "wav"));
                assertTrue(failure.getMessage().contains("稍后重试"));
            } finally {
                release.countDown();
            }
            assertEquals(2_000, first.get(10, TimeUnit.SECONDS).durationMs());
            assertEquals(2_000, second.get(10, TimeUnit.SECONDS).durationMs());
        }
        assertEquals(2_000, bounded.prepare(input, "wav").durationMs());
        gated.assertCleaned();
    }

    private byte[] tone(int seconds, String format) throws Exception {
        Path input = temporary.resolve("tone-" + seconds + "." + format);
        new KgfMediaInspector("ffprobe", "ffmpeg", 10).run(List.of("ffmpeg", "-v", "error", "-nostdin",
            "-threads", "1", "-filter_threads", "1", "-f", "lavfi", "-i",
            "sine=frequency=440:sample_rate=48000:duration=" + seconds, "-ac", "2", "-threads", "1",
            "-y", input.toString()));
        return Files.readAllBytes(input);
    }

    private static void assertPcm(VoicePreviewAudioPreparer.Clip clip, long frames) throws Exception {
        try (var audio = AudioSystem.getAudioInputStream(new ByteArrayInputStream(clip.bytes()))) {
            AudioFormat format = audio.getFormat();
            assertEquals(AudioFormat.Encoding.PCM_SIGNED, format.getEncoding());
            assertEquals(32_000, format.getSampleRate());
            assertEquals(16, format.getSampleSizeInBits());
            assertEquals(1, format.getChannels());
            assertFalse(format.isBigEndian());
            byte[] pcm = audio.readAllBytes();
            assertEquals(frames * 2, pcm.length);
            assertEquals(clip.durationMs(), pcm.length * 1000L / 2 / 32_000);
            int signalSamples = 0;
            for (int i = 0; i + 1 < pcm.length; i += 2) {
                int sample = (short) ((pcm[i] & 0xff) | (pcm[i + 1] << 8));
                if (Math.abs(sample) > 32) signalSamples++;
            }
            assertTrue(signalSamples > frames * 0.9, "试听输出被替换成静音或填充了静音");
        }
    }

    private static class TrackingInspector extends KgfMediaInspector {
        private final List<Path> temporaryFiles = Collections.synchronizedList(new ArrayList<>());

        TrackingInspector(long timeoutSeconds) {
            super("ffprobe", "ffmpeg", timeoutSeconds);
        }

        @Override
        String run(List<String> command) {
            for (String argument : command) {
                if (argument.contains("kgf-voice-preview-")) temporaryFiles.add(Path.of(argument));
            }
            return super.run(command);
        }

        void assertCleaned() {
            assertFalse(temporaryFiles.isEmpty());
            for (Path file : temporaryFiles) assertFalse(Files.exists(file), "试听临时文件未清理: " + file);
        }
    }
}
