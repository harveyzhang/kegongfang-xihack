package org.dromara.kgf.biz.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.dromara.kgf.ai.minimax.speech.SpeechResult;
import org.dromara.kgf.ai.minimax.speech.SubtitleSegment;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
class PublishHelpersTest {

    @Test
    void durationPrefersTheApiValueThenSubtitlesThenABitrateEstimate() {
        assertEquals(4200, KgfAudioService.durationOf(new SpeechResult(new byte[160], "mp3", 4200, 10, List.of())));
        assertEquals(3000, KgfAudioService.durationOf(new SpeechResult(new byte[160], "mp3", 0, 10,
            List.of(new SubtitleSegment("甲", 0, 3000)))));
        assertEquals(10, KgfAudioService.durationOf(new SpeechResult(new byte[160], "mp3", 0, 10, List.of())));
        assertEquals(1, KgfAudioService.durationOf(new SpeechResult(new byte[0], "mp3", 0, 0, List.of())));
    }

    @Test
    void translationInputHasTitleSummaryAndParsedLessons() {
        KgfCourse course = new KgfCourse();
        course.setTitle("课程");
        course.setSummary(null);
        KgfLesson lesson = new KgfLesson();
        lesson.setSeq(1);
        lesson.setTitle("标题");
        lesson.setScript("讲稿");
        lesson.setKeyPointsJson("[{\"text\":\"点\",\"anchors\":[\"P1\"]}]");
        lesson.setQuizJson(null);

        JsonNode json = KgfPublishPipeline.zhCourseJson(course, List.of(lesson));

        assertEquals("课程", json.get("title").asText());
        assertEquals("", json.get("summary").asText());
        assertEquals("P1", json.get("lessons").get(0).get("keyPoints").get(0).get("anchors").get(0).asText());
        assertEquals(0, json.get("lessons").get(0).get("quiz").size());
        assertTrue(json.toString().startsWith("{\"title\":\"课程\""));
    }

    @Test
    void avatarPresetsAreTwoMenAndTwoWomenWithTheFirstOneFemale() {
        assertEquals(4, KgfAvatarService.PRESETS.size());
        assertEquals(2, KgfAvatarService.PRESETS.stream().filter(p -> "female".equals(p.gender())).count());
        assertEquals(2, KgfAvatarService.PRESETS.stream().filter(p -> "male".equals(p.gender())).count());
        assertEquals("female", KgfAvatarService.PRESETS.get(0).gender());
        assertEquals(4, KgfAvatarService.PRESETS.stream().map(KgfAvatarService.Preset::label).distinct().count());
        assertTrue(KgfAvatarService.PRESETS.stream().allMatch(p -> p.prompt().contains("深蓝色渐变背景")
            && p.prompt().contains("正面半身") && p.prompt().contains("自然微笑")));
    }

    @Test
    void voiceProfilesKeepGenderAndMapAllThreeLanguages() {
        assertEquals(3, KgfAvatarService.VOICES.size());
        assertTrue(KgfAvatarService.voiceMatchesGender("male-default", "male"));
        assertEquals("Chinese (Mandarin)_Gentleman", KgfAvatarService.voiceIdFor("male-default", "zh"));
        assertEquals("English_Graceful_Lady", KgfAvatarService.voiceIdFor("female-default", "en"));
        assertTrue(KgfAvatarService.voiceMatchesGender("female-default", "female"));
        assertTrue(!KgfAvatarService.voiceMatchesGender("female-default", "male"));
        assertTrue(KgfAvatarService.voiceMatchesGender("male-default", ""));
    }

    @Test
    void imageFormatIsSniffedFromTheHeader() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0};
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0, 0, 0, 0};
        byte[] webp = {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P', 0};
        assertEquals(".png", KgfAvatarService.extensionOf(png));
        assertEquals(".jpg", KgfAvatarService.extensionOf(jpeg));
        assertEquals(".webp", KgfAvatarService.extensionOf(webp));
        assertEquals("image/png", KgfAvatarService.contentTypeOf(".png"));
        assertEquals("image/jpeg", KgfAvatarService.contentTypeOf(".jpg"));
    }
}
