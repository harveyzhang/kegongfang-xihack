package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("dev")
class PublishVoiceBoundaryTest {
    @Test void checkpointCannotRestoreAConcurrentlyRevokedVoiceConfirmation() {
        MpTestSupport.initTables(KgfCourse.class);
        KgfCourseMapper courses = mock(KgfCourseMapper.class);
        KgfPublishPipeline pipeline = mock(KgfPublishPipeline.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(pipeline, "courseMapper", courses);
        KgfCourse stale = new KgfCourse(); stale.setId(1L); stale.setTenantId("tenant");
        stale.setExtJson("{\"voicePreviewConfirmed\":true,\"lastVoicePreview\":{\"fingerprint\":\"stale\"},\"publishResume\":{\"version\":1}}");
        ReflectionTestUtils.invokeMethod(pipeline, "saveResume", stale);
        ArgumentCaptor<LambdaUpdateWrapper<KgfCourse>> update = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(courses).update(isNull(), update.capture());
        String sql = update.getValue().getSqlSet();
        assertTrue(sql.contains("JSON_SET"));
        assertTrue(sql.contains("publishResume"));
        assertFalse(update.getValue().getParamNameValuePairs().values().stream()
            .anyMatch(value -> value instanceof String s && (s.contains("voicePreviewConfirmed") || s.contains("lastVoicePreview"))));
    }
}
