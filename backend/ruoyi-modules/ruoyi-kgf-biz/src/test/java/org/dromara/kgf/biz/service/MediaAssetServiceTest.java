package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.biz.domain.KgfMediaAsset;
import org.dromara.kgf.biz.domain.KgfMediaConsent;
import org.dromara.kgf.biz.domain.KgfCourseAssetRef;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.bo.MediaAssetBo;
import org.dromara.kgf.biz.domain.bo.MediaConsentBo;
import org.dromara.kgf.biz.mapper.KgfMediaAssetMapper;
import org.dromara.kgf.biz.mapper.KgfMediaAuditMapper;
import org.dromara.kgf.biz.mapper.KgfMediaConsentMapper;
import org.dromara.kgf.biz.mapper.KgfMediaJobMapper;
import org.dromara.kgf.biz.mapper.KgfCourseAssetRefMapper;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.mock.web.MockMultipartFile;

import java.io.Serializable;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 真人资产第一阶段：元数据、授权、撤回、删除和审计幂等。 */
@Tag("dev")
class MediaAssetServiceTest {

    private final KgfMediaAssetMapper assetMapper = mock(KgfMediaAssetMapper.class);
    private final KgfMediaConsentMapper consentMapper = mock(KgfMediaConsentMapper.class);
    private final KgfMediaJobMapper jobMapper = mock(KgfMediaJobMapper.class);
    private final KgfMediaAuditMapper auditMapper = mock(KgfMediaAuditMapper.class);
    private final KgfMediaObjectStore objectStore = mock(KgfMediaObjectStore.class);
    private final KgfCourseAssetRefMapper courseAssetRefMapper = mock(KgfCourseAssetRefMapper.class);
    private final KgfCourseMapper courseMapper = mock(KgfCourseMapper.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);

    private KgfMediaAssetService service;
    private KgfMediaAsset asset;
    private org.mockito.MockedStatic<org.dromara.common.satoken.utils.LoginHelper> login;

    @BeforeAll
    static void initTables() {
        TenantTestSupport.withoutTenancy();
        MpTestSupport.initTables(KgfMediaAsset.class, KgfMediaConsent.class, KgfCourseAssetRef.class, KgfCourse.class, org.dromara.kgf.biz.domain.KgfMediaAudit.class, org.dromara.kgf.biz.domain.KgfMediaJob.class);
    }

    @BeforeEach
    void setUp() {
        login = org.mockito.Mockito.mockStatic(org.dromara.common.satoken.utils.LoginHelper.class,
            org.mockito.Mockito.withSettings().mockMaker(org.mockito.MockMakers.INLINE));
        login.when(org.dromara.common.satoken.utils.LoginHelper::getUserId).thenReturn(99L);
        asset = new KgfMediaAsset();
        asset.setId(10L);
        asset.setOwnerId(99L);
        asset.setTenantId("000000");
        asset.setKind(KgfMediaAsset.VOICE);
        asset.setDisplayName("本人声音");
        asset.setContentType("audio/wav");
        asset.setStatus(KgfMediaAsset.CONSENT_PENDING);
        asset.setVersion(1);
        when(assetMapper.selectById(any(Serializable.class))).thenReturn(asset);
        when(assetMapper.selectOne(any())).thenReturn(asset);
        KgfMediaConsent consent = new KgfMediaConsent();
        consent.setId(77L);
        consent.setAssetId(10L);
        consent.setSubjectId(99L);
        consent.setTenantId("000000");
        when(consentMapper.selectById(any(Serializable.class))).thenReturn(consent);
        KgfCourse course = new KgfCourse();
        course.setId(100L);
        course.setTenantId("000000");
        course.setCreateBy(99L);
        course.setStatus(KgfCourse.REVIEW);
        when(courseMapper.selectById(any(Serializable.class))).thenReturn(course);
        when(courseMapper.selectOne(any())).thenReturn(course);
        when(courseMapper.update(any(), any())).thenReturn(1);
        doAnswer(inv -> {
            Consumer<TransactionStatus> action = inv.getArgument(0);
            action.accept(mock(TransactionStatus.class));
            return null;
        }).when(tx).executeWithoutResult(any());
        service = new KgfMediaAssetService(assetMapper, consentMapper, jobMapper, auditMapper, objectStore, courseAssetRefMapper, courseMapper, tx, new KgfMediaInspector("ffprobe", "ffmpeg", 10), mock(org.springframework.context.ApplicationEventPublisher.class), mock(org.springframework.beans.factory.ObjectProvider.class));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "enabled", true);
        when(auditMapper.selectCount(any())).thenReturn(1L);
        when(jobMapper.selectCount(any())).thenReturn(1L);
    }

    @AfterEach
    void closeLogin() {
        if (login != null) login.close();
    }

    @Test
    void createKeepsAssetPendingAndDoesNotExposeObjectKey() {
        MediaAssetBo bo = new MediaAssetBo();
        bo.setKind("voice");
        bo.setDisplayName("本人声音");
        bo.setContentType("audio/wav");
        bo.setObjectKey("kgf/private/stub.wav");

        var result = service.create(bo);

        assertEquals("consent_pending", result.status());
        assertFalse(result.toString().contains("kgf/private/stub.wav"));
        verify(auditMapper).insert(any(org.dromara.kgf.biz.domain.KgfMediaAudit.class));
    }

    @Test
    void ignoresClientObjectKeyAndRejectsWrongMediaType() {
        MediaAssetBo url = new MediaAssetBo();
        url.setKind("voice");
        url.setDisplayName("声音");
        url.setContentType("audio/wav");
        url.setObjectKey("https://example.invalid/media.wav");
        assertEquals("consent_pending", service.create(url).status());

        MediaAssetBo wrongType = new MediaAssetBo();
        wrongType.setKind("voice");
        wrongType.setDisplayName("声音");
        wrongType.setContentType("video/mp4");
        assertThrows(ServiceException.class, () -> service.create(wrongType));
        verify(assetMapper, org.mockito.Mockito.times(1)).insert(any(KgfMediaAsset.class));
    }

    @Test
    void consentMovesInspectedImageToReadyAndRecordsConsentAudit() {
        asset.setKind(KgfMediaAsset.AVATAR);
        asset.setContentType("image/jpeg");
        asset.setObjectKey("kgf/media-assets/000000/0/avatar.jpg");
        asset.setFileSize(3L);
        asset.setSha256("a".repeat(64));
        MediaConsentBo bo = new MediaConsentBo();
        bo.setSubjectId(99L);
        bo.setScope("课程讲解");
        bo.setPurpose("课工坊课程发布");
        when(consentMapper.insert(any(KgfMediaConsent.class))).thenAnswer(inv -> {
            inv.<KgfMediaConsent>getArgument(0).setId(77L);
            return 1;
        });

        var result = service.consent(10L, bo);

        assertEquals(KgfMediaAsset.READY, result.status());
        assertEquals(77L, result.consentId());
        verify(jobMapper, never()).insert(any(org.dromara.kgf.biz.domain.KgfMediaJob.class));
        verify(auditMapper).insert(any(org.dromara.kgf.biz.domain.KgfMediaAudit.class));
    }

    @Test
    void legacyMetadataAssetCannotBecomeReadyWithoutUploadedObject() {
        MediaAssetBo bo = new MediaAssetBo();
        bo.setKind("voice");
        bo.setDisplayName("旧声音");
        bo.setContentType("audio/wav");
        var created = service.create(bo);

        MediaConsentBo consent = new MediaConsentBo();
        consent.setSubjectId(99L);
        consent.setScope("课程讲解");
        consent.setPurpose("课工坊课程发布");

        assertThrows(ServiceException.class, () -> service.consent(created.id(), consent));
        verify(consentMapper, never()).insert(any(KgfMediaConsent.class));
    }

    @Test
    void audioProcessingAssetCannotBeConsentedBeforeServerDurationParse() {
        asset.setStatus(KgfMediaAsset.PROCESSING);
        asset.setObjectKey("kgf/media-assets/000000/0/voice.wav");
        asset.setFileSize(3L);
        asset.setSha256("a".repeat(64));
        MediaConsentBo consent = new MediaConsentBo();
        consent.setSubjectId(99L);
        consent.setScope("课程讲解");
        consent.setPurpose("课工坊课程发布");

        assertThrows(ServiceException.class, () -> service.consent(10L, consent));
        verify(consentMapper, never()).insert(any(KgfMediaConsent.class));
    }

    @Test
    void consentRequiresExplicitSubjectAndScope() {
        MediaConsentBo missing = new MediaConsentBo();
        assertThrows(ServiceException.class, () -> service.consent(10L, missing));

        missing.setSubjectId(99L);
        assertThrows(ServiceException.class, () -> service.consent(10L, missing));
    }

    @Test
    void revokeAndDeleteAreIdempotentAndKeepAuditPath() {
        asset.setStatus(KgfMediaAsset.READY);
        asset.setConsentId(77L);
        asset.setObjectKey("kgf/private/original.wav");
        service.revoke(10L);
        assertEquals(KgfMediaAsset.REVOKED, asset.getStatus());
        service.revoke(10L);
        verify(auditMapper).insert(any(org.dromara.kgf.biz.domain.KgfMediaAudit.class));

        service.delete(10L);
        assertEquals(KgfMediaAsset.DELETED, asset.getStatus());
        assertEquals("kgf/private/original.wav", asset.getObjectKey());
        verify(objectStore, never()).deleteQuietly(any());
        service.delete(10L);
        verify(auditMapper, org.mockito.Mockito.times(2)).insert(any(org.dromara.kgf.biz.domain.KgfMediaAudit.class));
    }

    @Test
    void onlyReadyAssetCanBeReferencedByCoursePipeline() {
        assertThrows(ServiceException.class, () -> service.requireReady(10L));
        asset.setStatus(KgfMediaAsset.READY);
        asset.setConsentId(77L);
        asset.setContentType("image/jpeg");
        asset.setObjectKey("kgf/media-assets/000000/0/voice.wav");
        asset.setFileSize(3L);
        asset.setSha256("a".repeat(64));
        assertEquals(asset, service.requireReady(10L));
        asset.setStatus(KgfMediaAsset.REVOKED);
        assertThrows(ServiceException.class, () -> service.requireReady(10L));
    }

    @Test
    void tenantMismatchIsRejectedBeforeOwnerChecks() {
        assertFalse(KgfMediaAssetService.tenantMatches("tenant-b", "tenant-a"));
        assertTrue(KgfMediaAssetService.tenantMatches("tenant-a", "tenant-a"));
        assertFalse(KgfMediaAssetService.tenantMatches(null, "tenant-a"));
        assertFalse(KgfMediaAssetService.courseAccessAllowed("tenant-a", 1L, "tenant-b", 1L));
        assertFalse(KgfMediaAssetService.courseAccessAllowed("tenant-a", 1L, "tenant-a", 2L));
        assertTrue(KgfMediaAssetService.courseAccessAllowed("tenant-a", 1L, "tenant-a", 1L));
    }

    @Test
    void uploadGeneratesPrivateKeyAndVerifiesMimeSizeDurationAndSha256() throws Exception {
        byte[] wav = validWav(4);
        String hash = org.dromara.kgf.biz.support.LedgerCrypto.sha256Hex(wav);
        var file = new MockMultipartFile("file", "voice.wav", "audio/wav", wav);

        when(assetMapper.insert(any(KgfMediaAsset.class))).thenAnswer(inv -> {
            inv.<KgfMediaAsset>getArgument(0).setId(55L);
            return 1;
        });

        var result = service.upload("voice", "我的声音", file, hash, 4L);

        assertEquals("consent_pending", result.status());
        assertEquals(4L, result.durationSeconds());
        verify(objectStore).put(org.mockito.ArgumentMatchers.startsWith("kgf/media-assets/"), any(byte[].class), org.mockito.ArgumentMatchers.eq("audio/wav"));
        verify(assetMapper).insert(any(KgfMediaAsset.class));
    }

    @Test
    void uploadRejectsShaMismatchAndInvalidDuration() {
        byte[] wav = new byte[] {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'A', 'V', 'E'};
        var file = new MockMultipartFile("file", "voice.wav", "audio/wav", wav);
        assertThrows(ServiceException.class, () -> service.upload("voice", "声音", file, "0".repeat(64), 4L));
        assertThrows(ServiceException.class, () -> service.upload("voice", "声音", file,
            org.dromara.kgf.biz.support.LedgerCrypto.sha256Hex(wav), 0L));
        verify(objectStore, never()).put(any(), any(), any());
    }

    @Test
    void uploadUsesInspectedDurationInsteadOfTheClientClaim() {
        byte[] wav = validWav(4);
        var file = new MockMultipartFile("file", "voice.wav", "audio/wav", wav);
        assertEquals(4L, service.upload("voice", "声音", file,
            org.dromara.kgf.biz.support.LedgerCrypto.sha256Hex(wav), 999L).durationSeconds());
    }

    @Test
    void uploadRejectsCorruptWavAndCorruptMp3BeforeStorage() {
        byte[] corrupt = new byte[] {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'A', 'V', 'E'};
        var corruptFile = new MockMultipartFile("file", "voice.wav", "audio/wav", corrupt);
        assertThrows(ServiceException.class, () -> service.upload("voice", "损坏声音", corruptFile,
            org.dromara.kgf.biz.support.LedgerCrypto.sha256Hex(corrupt), 4L));

        byte[] mp3 = new byte[] {'I', 'D', '3', 1, 2, 3};
        var mp3File = new MockMultipartFile("file", "voice.mp3", "audio/mpeg", mp3);
        when(assetMapper.insert(any(KgfMediaAsset.class))).thenAnswer(inv -> {
            inv.<KgfMediaAsset>getArgument(0).setId(56L);
            return 1;
        });
        assertThrows(ServiceException.class, () -> service.upload("voice", "损坏声音", mp3File,
            org.dromara.kgf.biz.support.LedgerCrypto.sha256Hex(mp3), 4L));
        verify(objectStore, never()).put(any(), any(), any());
    }

    @Test
    void imageUploadRemainsConsentPendingWithoutDuration() throws Exception {
        java.io.ByteArrayOutputStream pngBytes = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", pngBytes);
        byte[] png = pngBytes.toByteArray();
        var file = new MockMultipartFile("file", "avatar.png", "image/png", png);
        when(assetMapper.insert(any(KgfMediaAsset.class))).thenAnswer(inv -> {
            inv.<KgfMediaAsset>getArgument(0).setId(57L);
            return 1;
        });
        var result = service.upload("avatar", "头像", file,
            org.dromara.kgf.biz.support.LedgerCrypto.sha256Hex(png), null);
        assertEquals("consent_pending", result.status());
        assertEquals(null, result.durationSeconds());
    }

    @Test
    void previewUrlIsShortLivedAndOnlyReadyAssetsCanPreview() {
        asset.setStatus(KgfMediaAsset.READY);
        asset.setConsentId(77L);
        asset.setContentType("image/jpeg");
        asset.setObjectKey("kgf/media-assets/t/1/a.wav");
        asset.setFileSize(3L);
        asset.setSha256("a".repeat(64));
        when(objectStore.presignGet("kgf/media-assets/t/1/a.wav", java.time.Duration.ofSeconds(120)))
            .thenReturn("https://minio.invalid/signed");
        var preview = service.preview(10L);
        assertEquals("https://minio.invalid/signed", preview.url());
        assertTrue(preview.expiresAt().isAfter(java.time.Instant.now()));
        asset.setStatus(KgfMediaAsset.REVOKED);
        assertThrows(ServiceException.class, () -> service.preview(10L));
    }

    @Test
    void revokeInvalidatesActiveCourseReferences() {
        asset.setStatus(KgfMediaAsset.READY);
        asset.setConsentId(77L);
        asset.setObjectKey("kgf/media-assets/000000/0/voice.wav");
        asset.setFileSize(3L);
        asset.setSha256("a".repeat(64));
        service.revoke(10L);
        verify(courseAssetRefMapper).update(any(), any());
    }

    @Test
    void readyAssetCanBindCourseVersionAndGateReadsOnlyActiveRefs() {
        asset.setStatus(KgfMediaAsset.READY);
        asset.setConsentId(77L);
        asset.setContentType("image/jpeg");
        asset.setObjectKey("kgf/media-assets/000000/0/avatar.jpg");
        asset.setFileSize(3L);
        asset.setSha256("a".repeat(64));
        when(courseAssetRefMapper.selectOne(any())).thenReturn(null);
        when(courseAssetRefMapper.insert(any(KgfCourseAssetRef.class))).thenAnswer(inv -> {
            inv.<KgfCourseAssetRef>getArgument(0).setId(88L);
            return 1;
        });
        var ref = service.bindCourseAsset(100L, 10L, "voice");
        assertEquals(88L, ref.id());
        verify(courseAssetRefMapper).insert(any(KgfCourseAssetRef.class));
        when(courseAssetRefMapper.selectList(any())).thenReturn(List.of());
        service.requireReadyForCourse(100L);
    }

    private static byte[] validWav(int durationSeconds) {
        int sampleRate = 1_000;
        int channels = 1;
        int bitsPerSample = 16;
        int byteRate = sampleRate * channels * bitsPerSample / 8;
        int dataSize = byteRate * durationSeconds;
        ByteBuffer buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN);
        putAscii(buffer, "RIFF");
        buffer.putInt(36 + dataSize);
        putAscii(buffer, "WAVE");
        putAscii(buffer, "fmt ");
        buffer.putInt(16);
        buffer.putShort((short) 1);
        buffer.putShort((short) channels);
        buffer.putInt(sampleRate);
        buffer.putInt(byteRate);
        buffer.putShort((short) (channels * bitsPerSample / 8));
        buffer.putShort((short) bitsPerSample);
        putAscii(buffer, "data");
        buffer.putInt(dataSize);
        buffer.position(buffer.position() + dataSize);
        return buffer.array();
    }

    private static void putAscii(ByteBuffer buffer, String text) {
        for (int i = 0; i < text.length(); i++) {
            buffer.put((byte) text.charAt(i));
        }
    }
}
