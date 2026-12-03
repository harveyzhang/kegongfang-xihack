package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.ai.minimax.AiApiException;
import org.dromara.kgf.ai.minimax.AsrClient;
import org.dromara.kgf.ai.minimax.SpeechClient;
import org.dromara.kgf.ai.minimax.asr.AsrRequest;
import org.dromara.kgf.ai.minimax.asr.AsrResult;
import org.dromara.kgf.ai.minimax.speech.SpeechRequest;
import org.dromara.kgf.ai.minimax.speech.SpeechResult;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.dromara.kgf.biz.domain.KgfMedia;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfLessonMapper;
import org.dromara.kgf.biz.mapper.KgfMediaMapper;
import org.dromara.kgf.biz.support.CourseJson;
import org.dromara.kgf.biz.support.LedgerCrypto;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 语音自检：字节核对、识别回测、未通过重新合成一次、仍不通过置 flagged、识别接口出错不重合成、识别并发不超过 2。 */
@Tag("dev")
class AudioCheckTest {

    private static final Map<String, String> SCRIPTS = Map.of(
        "zh", "大家好，欢迎学习开店准备。开店前三十分钟到岗打卡。",
        "en", "Welcome to the store opening class. Please clock in thirty minutes early.",
        "ja", "皆さん、こんにちは。開店準備の授業へようこそ。");

    private final KgfCourseMapper courseMapper = mock(KgfCourseMapper.class);
    private final KgfLessonMapper lessonMapper = mock(KgfLessonMapper.class);
    private final KgfMediaMapper mediaMapper = mock(KgfMediaMapper.class);
    private final SpeechClient speechClient = mock(SpeechClient.class);
    private final AsrClient asrClient = mock(AsrClient.class);
    private final KgfMediaStore mediaStore = mock(KgfMediaStore.class);

    /** 假对象存储：key → 字节。 */
    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    private final List<KgfMedia> mediaRows = new ArrayList<>();
    private KgfCourse course;
    private KgfAudioService service;

    @BeforeAll
    static void registerTables() {
        MpTestSupport.initTables(KgfCourse.class, KgfLesson.class, KgfMedia.class);
    }

    @BeforeEach
    void setUp() {
        course = new KgfCourse();
        course.setId(1L);
        course.setTenantId("000000");
        course.setVersion(1);
        course.setEvalJson("{\"flagged\":false}");
        course.setComplianceJson("{\"issues\":[]}");
        course.setFlagged("0");
        when(courseMapper.selectById(any(java.io.Serializable.class))).thenAnswer(inv -> course);

        List<KgfLesson> lessons = new ArrayList<>();
        long id = 100;
        for (String lang : List.of("zh", "en", "ja")) {
            KgfLesson lesson = new KgfLesson();
            lesson.setId(++id);
            lesson.setCourseId(1L);
            lesson.setLang(lang);
            lesson.setSeq(1);
            lesson.setScript(SCRIPTS.get(lang));
            lessons.add(lesson);

            byte[] audio = ("音频-" + lang).getBytes(StandardCharsets.UTF_8);
            String key = "k-" + lang;
            objects.put(key, audio);
            KgfMedia media = new KgfMedia();
            media.setId(200 + id);
            media.setCourseId(1L);
            media.setLessonId(lesson.getId());
            media.setLang(lang);
            media.setKind(KgfMedia.AUDIO);
            media.setObjectKey(key);
            media.setMetaJson("{\"bytes\":" + audio.length + ",\"sha256\":\"" + LedgerCrypto.sha256Hex(audio) + "\"}");
            mediaRows.add(media);
        }
        when(lessonMapper.selectList(any())).thenReturn(lessons);
        when(mediaMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(mediaRows));
        when(mediaMapper.insert(any(KgfMedia.class))).thenAnswer(inv -> {
            KgfMedia media = inv.getArgument(0);
            media.setId(900L + mediaRows.size());
            return 1;
        });

        when(mediaStore.get(anyString())).thenAnswer(inv -> objects.get(inv.getArgument(0)));
        org.mockito.Mockito.doAnswer(inv -> {
            objects.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(mediaStore).put(anyString(), any(byte[].class), anyString());

        when(speechClient.synthesize(any(AiCallMeta.class), any(SpeechRequest.class))).thenAnswer(inv -> {
            SpeechRequest request = inv.getArgument(1);
            return new SpeechResult(("新音频-" + request.language()).getBytes(StandardCharsets.UTF_8), "mp3", 5000, 20,
                List.of());
        });

        KgfVoiceResolver voices = mock(KgfVoiceResolver.class);
        when(voices.forCourse(any(), anyString())).thenAnswer(i -> {
            String selectedProfile = KgfAudioService.voiceProfileId(i.getArgument(0));
            if (selectedProfile.isBlank()) selectedProfile = "female-default";
            return new KgfVoiceResolver.Selection(selectedProfile, KgfAvatarService.voiceIdFor(selectedProfile, i.getArgument(1)), null, null, null, null);
        });
        service = new KgfAudioService(courseMapper, lessonMapper, mediaMapper, speechClient, asrClient, mediaStore, voices,
            mock(VoicePreviewAudioPreparer.class)) {
            @Override
            String currentTenantId() {
                return "000000";
            }

            @Override
            <T> T inTenant(String tenantId, Supplier<T> task) {
                return task.get();
            }
        };
    }

    /** 识别结果：按语种给出讲稿原文（识别准确）。 */
    private void asrReturnsTheScript() {
        when(asrClient.transcribe(any(AiCallMeta.class), any(AsrRequest.class))).thenAnswer(inv -> {
            AsrRequest request = inv.getArgument(1);
            return new AsrResult(SCRIPTS.get(request.language()), 10);
        });
    }

    private JsonNode storedCheck(KgfMedia media) {
        return CourseJson.readOrNull(media.getMetaJson()).get("check");
    }

    private String courseFlagFromUpdate() {
        ArgumentCaptor<LambdaUpdateWrapper<KgfCourse>> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(courseMapper).update(isNull(), captor.capture());
        return captor.getValue().getParamNameValuePairs().values().stream()
            .filter(v -> "0".equals(v) || "1".equals(v)).map(Object::toString).findFirst().orElse("?");
    }

    @Test
    void synthesisUsesTheSelectedMaleVoiceProfile() {
        course.setExtJson("{\"voiceProfileId\":\"male-default\"}");
        KgfLesson lesson = new KgfLesson();
        lesson.setId(501L);
        lesson.setCourseId(course.getId());
        lesson.setLang("zh");
        lesson.setSeq(1);
        lesson.setScript("欢迎学习。");

        service.synthesize(course, lesson);

        ArgumentCaptor<SpeechRequest> captor = ArgumentCaptor.forClass(SpeechRequest.class);
        verify(speechClient).synthesize(any(AiCallMeta.class), captor.capture());
        assertEquals("Chinese (Mandarin)_Gentleman", captor.getValue().voiceId());
    }

    @Test
    void synthesisDoesNotSendSourceAnchorsToSpeechProvider() {
        KgfLesson lesson = new KgfLesson();
        lesson.setId(502L);
        lesson.setCourseId(course.getId());
        lesson.setLang("zh");
        lesson.setSeq(1);
        lesson.setScript("茶树最早生长在中国西南地区 [P3]。");

        service.synthesize(course, lesson);

        ArgumentCaptor<SpeechRequest> captor = ArgumentCaptor.forClass(SpeechRequest.class);
        verify(speechClient).synthesize(any(AiCallMeta.class), captor.capture());
        assertEquals("茶树最早生长在中国西南地区。", captor.getValue().text());
    }

    @Test
    void allCleanClipsPassWithoutResynthesis() {
        asrReturnsTheScript();

        List<KgfAudioService.ClipResult> results = service.checkAll(1L, true);

        assertEquals(3, results.size());
        assertEquals(List.of("zh", "en", "ja"), results.stream().map(r -> r.media().getLang()).toList());
        for (KgfAudioService.ClipResult result : results) {
            assertTrue(result.check().passed());
            assertTrue(result.check().bytesOk());
            assertEquals("sha256", result.check().bytesBasis());
            assertEquals(1.0, result.check().similarity());
            assertFalse(result.resynthesized());
            JsonNode saved = storedCheck(result.media());
            assertTrue(saved.get("passed").asBoolean());
            assertTrue(saved.get("bytesOk").asBoolean());
            assertEquals(SCRIPTS.get(result.media().getLang()), saved.get("asrText").asText());
        }
        verify(speechClient, never()).synthesize(any(AiCallMeta.class), any(SpeechRequest.class));
        verify(mediaMapper, times(3)).update(isNull(), any());
        assertEquals("0", courseFlagFromUpdate());
    }

    @Test
    void successfulSelfCheckRemovesOnlyItsJsonField() {
        course.setExtJson("{\"backgroundMusic\":{\"mediaId\":\"20\"},\"qa\":{\"enabled\":true},\"audioCheck\":{\"failed\":1}}");
        asrReturnsTheScript();
        service.checkAll(1L, false);
        ArgumentCaptor<LambdaUpdateWrapper<KgfCourse>> update = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(courseMapper).update(isNull(), update.capture());
        assertTrue(update.getValue().getSqlSet().contains("JSON_REMOVE"));
        assertTrue(update.getValue().getSqlSet().contains("'$.audioCheck'"));
        assertFalse(update.getValue().getParamNameValuePairs().values().stream()
            .anyMatch(value -> value instanceof String text && text.contains("backgroundMusic")));
    }

    @Test
    void failedSelfCheckSetsOnlyItsJsonField() {
        course.setExtJson("{\"backgroundMusic\":{\"mediaId\":\"20\"},\"qa\":{\"enabled\":true}}");
        when(asrClient.transcribe(any(AiCallMeta.class), any(AsrRequest.class)))
            .thenReturn(new AsrResult("不同的识别内容", 10));
        service.checkAll(1L, false);
        ArgumentCaptor<LambdaUpdateWrapper<KgfCourse>> update = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(courseMapper).update(isNull(), update.capture());
        assertTrue(update.getValue().getSqlSet().contains("JSON_SET"));
        assertTrue(update.getValue().getSqlSet().contains("'$.audioCheck'"));
        assertFalse(update.getValue().getParamNameValuePairs().values().stream()
            .anyMatch(value -> value instanceof String text && text.contains("backgroundMusic")));
    }

    @Test
    void checkRunsTheSameWayWithoutResynthesisWhenAskedNotTo() {
        // 英文识别得一塌糊涂，但「手动重新自检」不重新合成
        when(asrClient.transcribe(any(AiCallMeta.class), any(AsrRequest.class))).thenAnswer(inv -> {
            AsrRequest request = inv.getArgument(1);
            return new AsrResult("en".equals(request.language()) ? "completely unrelated words here" : SCRIPTS.get(request.language()), 10);
        });

        List<KgfAudioService.ClipResult> results = service.checkAll(1L, false);

        KgfAudioService.ClipResult en = results.get(1);
        assertFalse(en.check().passed());
        assertTrue(en.check().similarity() < 0.5);
        assertFalse(en.resynthesized());
        verify(speechClient, never()).synthesize(any(AiCallMeta.class), any(SpeechRequest.class));
        assertEquals("1", courseFlagFromUpdate());
    }

    @Test
    void failedClipIsResynthesizedOnceAndRecheckedThenPasses() {
        Long oldEnId = mediaRows.get(1).getId();
        AtomicInteger enCalls = new AtomicInteger();
        when(asrClient.transcribe(any(AiCallMeta.class), any(AsrRequest.class))).thenAnswer(inv -> {
            AsrRequest request = inv.getArgument(1);
            if ("en".equals(request.language()) && enCalls.getAndIncrement() == 0) {
                return new AsrResult("mumble mumble", 10);
            }
            return new AsrResult(SCRIPTS.get(request.language()), 10);
        });

        List<KgfAudioService.ClipResult> results = service.checkAll(1L, true);

        KgfAudioService.ClipResult en = results.get(1);
        assertTrue(en.resynthesized());
        assertTrue(en.check().passed());
        assertTrue(en.check().bytesOk());
        assertEquals(2, enCalls.get(), "识别一次、重新合成后再识别一次");
        verify(speechClient, times(1)).synthesize(any(AiCallMeta.class), any(SpeechRequest.class));
        verify(mediaMapper).deleteById(oldEnId);
        verify(mediaStore).deleteQuietly("k-en");
        assertTrue(en.media().getObjectKey().startsWith("kgf/audio/000000/1/v1/en-1-"));
        assertTrue(storedCheck(en.media()).get("resynthesized").asBoolean());
        assertEquals("0", courseFlagFromUpdate());
    }

    @Test
    void stillFailingAfterResynthesisFlagsTheCourseWithoutLooping() {
        when(asrClient.transcribe(any(AiCallMeta.class), any(AsrRequest.class))).thenAnswer(inv -> {
            AsrRequest request = inv.getArgument(1);
            return new AsrResult("ja".equals(request.language()) ? "全然違う内容です" : SCRIPTS.get(request.language()), 10);
        });

        List<KgfAudioService.ClipResult> results = service.checkAll(1L, true);

        KgfAudioService.ClipResult ja = results.get(2);
        assertTrue(ja.resynthesized());
        assertFalse(ja.check().passed());
        verify(speechClient, times(1)).synthesize(any(AiCallMeta.class), any(SpeechRequest.class));
        verify(asrClient, times(4)).transcribe(any(AiCallMeta.class), any(AsrRequest.class));
        assertEquals("1", courseFlagFromUpdate());
    }

    @Test
    void asrApiErrorIsRecordedWithoutResynthesisAndStillFlags() {
        when(asrClient.transcribe(any(AiCallMeta.class), any(AsrRequest.class))).thenAnswer(inv -> {
            AsrRequest request = inv.getArgument(1);
            if ("ja".equals(request.language())) {
                throw new AiApiException("TIMEOUT", 0, "请求超时", null, true);
            }
            return new AsrResult(SCRIPTS.get(request.language()), 10);
        });

        List<KgfAudioService.ClipResult> results = service.checkAll(1L, true);

        KgfAudioService.ClipResult ja = results.get(2);
        assertFalse(ja.check().passed());
        assertTrue(ja.check().error().contains("语音识别失败"));
        assertTrue(ja.check().bytesOk(), "字节核对仍然完成");
        assertFalse(ja.resynthesized(), "接口出错重新合成也没用，不花这笔 TTS");
        verify(speechClient, never()).synthesize(any(AiCallMeta.class), any(SpeechRequest.class));
        assertTrue(storedCheck(ja.media()).get("error").asText().contains("TIMEOUT"));
        assertEquals("1", courseFlagFromUpdate());
    }

    @Test
    void bytesThatDoNotMatchFailEvenWhenTheTranscriptIsPerfect() {
        asrReturnsTheScript();
        objects.put("k-zh", "被损坏的字节".getBytes(StandardCharsets.UTF_8));

        List<KgfAudioService.ClipResult> results = service.checkAll(1L, false);

        KgfAudioService.ClipResult zh = results.get(0);
        assertFalse(zh.check().bytesOk());
        assertEquals(1.0, zh.check().similarity());
        assertFalse(zh.check().passed());
    }

    @Test
    void storageReadFailureIsReportedAsACheckError() {
        asrReturnsTheScript();
        when(mediaStore.get("k-en")).thenThrow(new IllegalStateException("连接被拒绝"));

        KgfAudioService.ClipResult en = service.checkAll(1L, false).get(1);

        assertFalse(en.check().passed());
        assertTrue(en.check().error().contains("读取对象存储失败"));
        verify(asrClient, times(2)).transcribe(any(AiCallMeta.class), any(AsrRequest.class));
    }

    @Test
    void legacyClipsWithoutAHashCompareByteCount() {
        byte[] audio = "旧语音".getBytes(StandardCharsets.UTF_8);
        assertEquals(new KgfAudioService.BytesCheck(true, "size"),
            KgfAudioService.compareBytes(audio, CourseJson.readOrNull("{\"bytes\":" + audio.length + "}")));
        assertEquals(new KgfAudioService.BytesCheck(false, "size"),
            KgfAudioService.compareBytes(audio, CourseJson.readOrNull("{\"bytes\":1}")));
        assertEquals(new KgfAudioService.BytesCheck(false, "size"), KgfAudioService.compareBytes(audio, null));
        assertEquals(new KgfAudioService.BytesCheck(true, "sha256"),
            KgfAudioService.compareBytes(audio, CourseJson.readOrNull("{\"sha256\":\"" + LedgerCrypto.sha256Hex(audio) + "\"}")));
    }

    @Test
    void recognitionConcurrencyNeverExceedsTwo() {
        // 补足到 6 段语音
        List<KgfMedia> originals = new ArrayList<>(mediaRows);
        for (int seq = 2; seq <= 2; seq++) {
            for (KgfMedia template : originals) {
                KgfMedia copy = new KgfMedia();
                copy.setId(template.getId() + seq * 1000L);
                copy.setCourseId(1L);
                copy.setLessonId(template.getLessonId());
                copy.setLang(template.getLang());
                copy.setKind(KgfMedia.AUDIO);
                copy.setObjectKey(template.getObjectKey());
                copy.setMetaJson(template.getMetaJson());
                mediaRows.add(copy);
            }
        }
        AtomicInteger running = new AtomicInteger();
        AtomicInteger peak = new AtomicInteger();
        when(asrClient.transcribe(any(AiCallMeta.class), any(AsrRequest.class))).thenAnswer(inv -> {
            int now = running.incrementAndGet();
            peak.accumulateAndGet(now, Math::max);
            Thread.sleep(60);
            running.decrementAndGet();
            AsrRequest request = inv.getArgument(1);
            return new AsrResult(SCRIPTS.get(request.language()), 10);
        });

        List<KgfAudioService.ClipResult> results = service.checkAll(1L, false);

        assertEquals(6, results.size());
        assertTrue(peak.get() <= 2, "并发峰值 " + peak.get());
        assertEquals(2, peak.get(), "确实并发了");
    }

    @Test
    void noAudioMeansNothingToCheck() {
        mediaRows.clear();
        assertThrows(ServiceException.class, () -> service.checkAll(1L, false));
        course = null;
        assertThrows(ServiceException.class, () -> service.checkAll(1L, false));
        assertNull(course);
        verify(asrClient, never()).transcribe(any(AiCallMeta.class), any(AsrRequest.class));
        verify(courseMapper, never()).update(any(), any());
    }
}
