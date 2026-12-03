package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.biz.domain.*;
import org.dromara.kgf.biz.mapper.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("dev")
class PublicVoiceProfileTest {
    @Test void profileRevocationBlocksPublicReadsEvenIfReferenceInvalidationHasNotFinished() {
        TenantTestSupport.withoutTenancy();
        MpTestSupport.initTables(KgfCourse.class, KgfMedia.class);
        KgfCourseMapper courses = mock(KgfCourseMapper.class);
        KgfMediaMapper media = mock(KgfMediaMapper.class);
        KgfMediaStore store = mock(KgfMediaStore.class);
        KgfVoiceResolver voices = mock(KgfVoiceResolver.class);
        KgfCourse course = new KgfCourse(); course.setId(10L); course.setTenantId("tenant"); course.setCreateBy(99L);
        course.setStatus("published"); course.setExtJson("{\"voiceProfileId\":\"personal:1\"}");
        when(courses.selectOne(any())).thenReturn(course);
        KgfMedia audio = new KgfMedia(); audio.setId(20L); audio.setCourseId(10L); audio.setKind("audio");
        when(media.selectById(any(java.io.Serializable.class))).thenReturn(audio);
        when(voices.forCourse(course, "zh")).thenThrow(new ServiceException("音色已撤回"));
        KgfPublicService service = new KgfPublicService(courses, mock(KgfLessonMapper.class), media,
            mock(KgfLedgerService.class), store, mock(KgfOrderMapper.class), mock(KgfMediaAssetService.class), voices);
        assertNull(service.featured());
        assertThrows(ServiceException.class, () -> service.course(10L, "zh"));
        assertThrows(ServiceException.class, () -> service.media(20L));
        verifyNoInteractions(store);
        verify(voices, times(3)).forCourse(course, "zh");
    }
}
