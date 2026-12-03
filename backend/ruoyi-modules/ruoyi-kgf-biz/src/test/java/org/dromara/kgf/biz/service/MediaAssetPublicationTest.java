package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.ai.minimax.ChatClient;
import org.dromara.kgf.ai.prompt.PromptTemplateService;
import org.dromara.kgf.biz.domain.*;
import org.dromara.kgf.biz.mapper.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.Serializable;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** 使用真实资产校验服务覆盖匿名读路径和无登录态的后台管线。 */
@Tag("dev")
class MediaAssetPublicationTest {
    private final KgfCourseMapper courses = mock(KgfCourseMapper.class);
    private final KgfLessonMapper lessons = mock(KgfLessonMapper.class);
    private final KgfMediaMapper media = mock(KgfMediaMapper.class);
    private final KgfMediaAssetMapper assets = mock(KgfMediaAssetMapper.class);
    private final KgfCourseAssetRefMapper refs = mock(KgfCourseAssetRefMapper.class);
    private final KgfMediaConsentMapper consents = mock(KgfMediaConsentMapper.class);
    private final KgfMediaJobMapper jobs = mock(KgfMediaJobMapper.class);
    private final KgfMediaAuditMapper audits = mock(KgfMediaAuditMapper.class);
    private final KgfMediaStore store = mock(KgfMediaStore.class);
    private KgfMediaAssetService gate;
    private KgfPublicService publicService;
    private KgfCourse course;
    private KgfMediaAsset asset;
    private KgfMediaConsent consent;
    private KgfCourseAssetRef ref;

    @BeforeAll
    static void tables() {
        TenantTestSupport.withoutTenancy();
        MpTestSupport.initTables(KgfCourse.class, KgfLesson.class, KgfMedia.class,
            KgfMediaAsset.class, KgfMediaConsent.class, KgfCourseAssetRef.class, KgfMediaAudit.class, KgfMediaJob.class);
    }

    @BeforeEach
    void setup() {
        course = new KgfCourse();
        course.setId(100L);
        course.setTenantId("tenant-a");
        course.setCreateBy(99L);
        course.setStatus(KgfCourse.PUBLISHED);
        course.setTitle("已发布课程");
        when(courses.selectOne(any())).thenReturn(course);
        when(courses.selectById(any(Serializable.class))).thenReturn(course);
        asset = new KgfMediaAsset();
        asset.setId(10L);
        asset.setTenantId("tenant-a");
        asset.setOwnerId(99L);
        asset.setKind(KgfMediaAsset.AVATAR);
        asset.setVersion(1);
        asset.setStatus(KgfMediaAsset.READY);
        asset.setConsentId(77L);
        asset.setObjectKey("kgf/media-assets/tenant-a/99/avatar.jpg");
        asset.setContentType("image/jpeg");
        asset.setFileSize(100L);
        asset.setSha256("a".repeat(64));
        when(assets.selectById(any(Serializable.class))).thenReturn(asset);
        consent = new KgfMediaConsent();
        consent.setAssetId(10L);
        consent.setSubjectId(99L);
        consent.setTenantId("tenant-a");
        when(consents.selectById(any(Serializable.class))).thenReturn(consent);
        ref = new KgfCourseAssetRef();
        ref.setCourseId(100L);
        ref.setTenantId("tenant-a");
        ref.setAssetId(10L);
        ref.setAssetVersion(1);
        ref.setRole(KgfMediaAsset.AVATAR);
        ref.setStatus(KgfCourseAssetRef.ACTIVE);
        when(refs.selectList(any())).thenReturn(List.of(ref));
        KgfMedia audio = new KgfMedia();
        audio.setId(20L);
        audio.setCourseId(100L);
        audio.setKind(KgfMedia.AUDIO);
        audio.setObjectKey("generated/audio.mp3");
        when(media.selectById(any(Serializable.class))).thenReturn(audio);
        gate = new KgfMediaAssetService(assets, consents, jobs, audits, store, refs, courses,
            mock(TransactionTemplate.class), mock(KgfMediaInspector.class), mock(org.springframework.context.ApplicationEventPublisher.class), mock(org.springframework.beans.factory.ObjectProvider.class));
        when(audits.selectCount(any())).thenReturn(1L);
        when(jobs.selectCount(any())).thenReturn(1L);
        ReflectionTestUtils.setField(gate, "enabled", true);
        publicService = new KgfPublicService(courses, lessons, media, mock(KgfLedgerService.class), store,
            mock(KgfOrderMapper.class), gate, mock(KgfVoiceResolver.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"invalidated", "revoked", "expired", "version", "tenant", "owner"})
    void publicCourseAndAudioAreDeniedAfterAuthorizationChanges(String change) {
        invalidate(change);
        assertThrows(ServiceException.class, () -> publicService.course(100L, "zh"));
        assertThrows(ServiceException.class, () -> publicService.media(20L));
        assertNull(publicService.featured());
        verify(store, never()).get(any());
    }

    @Test
    void anonymousPublishedCourseWithValidAuthorizationRemainsReadable() {
        assertEquals(100L, publicService.course(100L, "zh").id());
        assertDoesNotThrow(() -> publicService.media(20L));
        verify(store).get("generated/audio.mp3");
    }

    @Test
    void unboundAndFeatureDisabledCoursesKeepTheirExistingPublicPath() {
        when(refs.selectList(any())).thenReturn(List.of());
        assertNotNull(publicService.course(100L, "zh"));
        clearInvocations(refs, assets, consents);
        ReflectionTestUtils.setField(gate, "enabled", false);
        assertNotNull(publicService.course(100L, "zh"));
        assertNotNull(publicService.featured());
        verifyNoInteractions(refs, assets, consents);
    }

    @Test
    void disabledFeatureStillBlocksMarkedPublicCourseAndMediaWithoutAssetTableQueries() {
        course.setExtJson("{\"mediaAssetRefsPresent\":true}");
        ReflectionTestUtils.setField(gate, "enabled", false);
        assertThrows(ServiceException.class, () -> publicService.course(100L, "zh"));
        assertThrows(ServiceException.class, () -> publicService.media(20L));
        assertNull(publicService.featured());
        verifyNoInteractions(refs, assets, consents, jobs, audits, store);
    }

    @Test
    void enabledFeatureDoesNotHideMissingTablesAsAnUnboundCourse() {
        when(refs.selectList(any())).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("missing table"));
        assertThrows(org.springframework.dao.DataAccessResourceFailureException.class, () -> publicService.course(100L, "zh"));
        assertThrows(org.springframework.dao.DataAccessResourceFailureException.class, publicService::featured);
    }

    @Test
    void generationStopsBeforeAnyProviderCallWhenReferenceWasInvalidated() {
        invalidate("invalidated");
        CourseGenerator generator = mock(CourseGenerator.class);
        KgfSourceDocMapper docs = mock(KgfSourceDocMapper.class);
        KgfCoursePipeline pipeline = new KgfCoursePipeline(courses, docs, lessons, generator,
            mock(CourseEvaluator.class), mock(ComplianceService.class), mock(TransactionTemplate.class), gate);
        pipeline.execute(100L);
        verifyNoInteractions(generator, docs);
        verify(courses).update(any(), any());
    }

    @Test
    void publishStopsBeforeTranslationAndSynthesisAfterRevocation() {
        invalidate("revoked");
        ChatClient chat = mock(ChatClient.class);
        KgfAudioService audio = mock(KgfAudioService.class);
        KgfCoursePipeline failed = mock(KgfCoursePipeline.class);
        KgfPublishPipeline pipeline = new KgfPublishPipeline(courses, lessons, media, chat,
            mock(PromptTemplateService.class), store, audio, mock(KgfLedgerService.class),
            mock(KgfAvatarService.class), failed, mock(TransactionTemplate.class), gate, mock(KgfVoiceResolver.class));
        pipeline.execute(100L);
        verifyNoInteractions(chat, audio);
        verify(failed).markFailed(eq(100L), any(), any(ServiceException.class));
    }

    @Test
    void authorizationExpiringAfterLedgerStepStillPreventsPublishedState() {
        course.setStatus(KgfCourse.PUBLISHING);
        course.setVersion(1);
        KgfLesson lesson = new KgfLesson();
        lesson.setId(1L);
        lesson.setSeq(1);
        lesson.setLang("zh");
        lesson.setTitle("课节");
        lesson.setScript("讲稿");
        lesson.setKeyPointsJson("[]");
        lesson.setQuizJson("[]");
        when(lessons.selectList(any())).thenReturn(List.of(lesson));
        String content = org.dromara.kgf.biz.support.CanonicalJson.contentHash(course, List.of(lesson));
        String fingerprint = org.dromara.kgf.biz.support.LedgerCrypto.sha256Hex(
            content + "|voiceProfileId=" + KgfAudioService.voiceProfileId(course));
        var ext = org.dromara.kgf.biz.support.CourseJson.mapper().createObjectNode();
        var resume = ext.putObject(KgfPublishPipeline.RESUME);
        resume.put("version", 1);
        resume.put(KgfPublishPipeline.FINGERPRINT, fingerprint);
        resume.putObject(KgfPublishPipeline.TRANSLATE).put("en", true).put("ja", true);
        resume.putObject(org.dromara.kgf.biz.support.CourseStep.SELFCHECK).put("complete", true);
        course.setExtJson(ext.toString());
        KgfMedia current = new KgfMedia();
        var meta = org.dromara.kgf.biz.support.CourseJson.mapper().createObjectNode();
        meta.put("version", "1");
        meta.put("voiceProfileId", KgfAudioService.voiceProfileId(course));
        current.setMetaJson(meta.toString());
        when(media.selectOne(any())).thenReturn(current);
        when(assets.selectOne(any())).thenReturn(asset);
        KgfLedgerService ledger = mock(KgfLedgerService.class);
        when(ledger.findByObject(any(), org.mockito.ArgumentMatchers.anyLong(), any())).thenAnswer(inv -> {
            consent.setExpiresAt(new Date(0));
            KgfLedgerEntry entry = new KgfLedgerEntry();
            entry.setId(999L);
            return entry;
        });
        TransactionTemplate tx = mock(TransactionTemplate.class);
        doAnswer(inv -> {
            inv.<java.util.function.Consumer<org.springframework.transaction.TransactionStatus>>getArgument(0)
                .accept(mock(org.springframework.transaction.TransactionStatus.class));
            return null;
        }).when(tx).executeWithoutResult(any());
        KgfCoursePipeline failed = mock(KgfCoursePipeline.class);
        KgfPublishPipeline pipeline = new KgfPublishPipeline(courses, lessons, media, mock(ChatClient.class),
            mock(PromptTemplateService.class), store, mock(KgfAudioService.class), ledger,
            mock(KgfAvatarService.class), failed, tx, gate, mock(KgfVoiceResolver.class));

        pipeline.execute(100L);

        verify(ledger).findByObject(any(), org.mockito.ArgumentMatchers.anyLong(), any());
        verify(failed).markFailed(eq(100L), eq(org.dromara.kgf.biz.support.CourseStep.LEDGER), any(ServiceException.class));
        var updates = org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class);
        verify(courses, atLeastOnce()).update(any(), updates.capture());
        assertTrue(updates.getAllValues().stream().noneMatch(update -> {
            update.getSqlSet();
            return update.getParamNameValuePairs().containsValue(KgfCourse.PUBLISHED);
        }));
    }

    @Test
    void publicBackgroundMusicRequiresCurrentCourseSnapshotAndAllAssetGates() {
        KgfMedia background = new KgfMedia();
        background.setId(30L);
        background.setCourseId(100L);
        background.setTenantId("tenant-a");
        background.setCreateBy(99L);
        background.setKind(KgfMedia.BGM);
        background.setObjectKey("private/background.mp3");
        background.setContentType("audio/mpeg");
        var declaration = org.dromara.kgf.biz.support.CourseJson.mapper().createObjectNode();
        declaration.put("rightsConfirmed", true).put("scope", "本课程").put("confirmedBy", "99").put("volume", 0.15);
        background.setMetaJson(declaration.toString());
        var ext = org.dromara.kgf.biz.support.CourseJson.mapper().createObjectNode();
        declaration.put("mediaId", "30");
        ext.set(KgfBackgroundMusicService.EXT_FIELD, declaration);
        course.setExtJson(ext.toString());
        when(media.selectById(any(Serializable.class))).thenReturn(background);

        var view = publicService.course(100L, "zh");
        assertEquals("/kgf/public/media/30", view.backgroundMusicUrl());
        assertEquals(0.15, view.backgroundMusicVolume());
        assertNotNull(publicService.media(30L));
        verify(store).get("private/background.mp3");
        clearInvocations(store);
        asset.setStatus(KgfMediaAsset.REVOKED);
        assertThrows(ServiceException.class, () -> publicService.media(30L));
        verifyNoInteractions(store);
        asset.setStatus(KgfMediaAsset.READY);
        background.setTenantId("tenant-b");
        assertNull(publicService.media(30L));
        background.setTenantId("tenant-a");
        course.setExtJson("{}");
        assertNull(publicService.media(30L));
        assertNull(publicService.course(100L, "zh").backgroundMusicUrl());
        when(courses.selectOne(any())).thenReturn(null);
        assertNull(publicService.media(30L));
        verifyNoInteractions(store);
    }

    private void invalidate(String change) {
        switch (change) {
            case "invalidated" -> ref.setStatus(KgfCourseAssetRef.INVALIDATED);
            case "revoked" -> asset.setStatus(KgfMediaAsset.REVOKED);
            case "expired" -> consent.setExpiresAt(new Date(0));
            case "version" -> asset.setVersion(2);
            case "tenant" -> asset.setTenantId("tenant-b");
            case "owner" -> asset.setOwnerId(98L);
            default -> fail("unexpected test case");
        }
    }
}
