package org.dromara.kgf.biz.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Tag("dev")
class CourseSelectionTest {

    @Test
    void usesGenderDefaultWhenVoiceIsOmitted() {
        assertEquals("male-default", KgfCourseService.resolveVoiceProfileId("", "male"));
    }

    @Test
    void rejectsVoiceFromAnotherGender() {
        assertThrows(IllegalArgumentException.class,
            () -> KgfCourseService.resolveVoiceProfileId("female-default", "male"));
    }

    @Test
    void keepsPreviewTextShortByLanguage() {
        assertEquals(32, KgfCourseService.previewMaxChars("zh"));
        assertEquals(32, KgfCourseService.previewMaxChars("ja"));
        assertEquals(64, KgfCourseService.previewMaxChars("en"));
    }

    @Test
    void mapsPlatformProfileToLanguageSpecificProviderVoiceForPreview() {
        assertEquals("Chinese (Mandarin)_Gentleman", KgfCourseService.previewProviderVoiceId("male-default", "zh"));
        assertEquals("English_Trustworthy_Man", KgfCourseService.previewProviderVoiceId("male-default", "en"));
        assertThrows(IllegalArgumentException.class, () -> KgfCourseService.previewProviderVoiceId("custom-voice", "zh"));
    }

    @Test
    void keepsTheThreePlatformVoiceProfilesAvailable() {
        assertEquals(3, KgfAvatarService.VOICES.size());
        assertEquals("female-default", KgfAvatarService.VOICES.get(0).id());
        assertEquals("male-default", KgfAvatarService.VOICES.get(1).id());
        assertEquals("male-gentle", KgfAvatarService.VOICES.get(2).id());
    }
}
