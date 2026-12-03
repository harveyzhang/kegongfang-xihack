package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.kgf.biz.domain.KgfMediaAsset;
import org.dromara.kgf.biz.domain.KgfMediaAudit;
import org.dromara.kgf.biz.domain.KgfMediaConsent;
import org.dromara.kgf.biz.domain.KgfCourseAssetRef;
import org.dromara.kgf.biz.domain.KgfMediaJob;
import org.dromara.kgf.biz.domain.bo.MediaAssetBo;
import org.dromara.kgf.biz.domain.bo.MediaConsentBo;
import org.dromara.kgf.biz.domain.vo.MediaAssetVo;
import org.dromara.kgf.biz.domain.vo.MediaAuditVo;
import org.dromara.kgf.biz.domain.vo.MediaAssetPreviewVo;
import org.dromara.kgf.biz.domain.vo.CourseAssetRefVo;
import org.dromara.kgf.biz.mapper.KgfMediaAssetMapper;
import org.dromara.kgf.biz.mapper.KgfMediaAuditMapper;
import org.dromara.kgf.biz.mapper.KgfMediaConsentMapper;
import org.dromara.kgf.biz.mapper.KgfMediaJobMapper;
import org.dromara.kgf.biz.mapper.KgfCourseAssetRefMapper;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.support.CourseJson;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 真人讲师资产的 P1-P3 契约。
 * <p>
 * 本阶段接收媒体并写入私有对象存储，提供短时预览、授权生命周期和课程引用门禁；不调用真实供应商。
 * 资产必须处于 ready 才能被后续课程管线引用；撤回或删除会阻止新引用。
 */
@Service
@RequiredArgsConstructor
public class KgfMediaAssetService {

    private static final String INSPECTION_PROVIDER = "local-ffmpeg-v1";
    private static final String POLICY_DEFAULT = "kgf-media-consent-v1";
    private static final long MAX_AVATAR_BYTES = 100L * 1024 * 1024;
    private static final long MAX_VOICE_BYTES = 25L * 1024 * 1024;
    private static final Duration PREVIEW_TTL = Duration.ofSeconds(120);

    @Value("${kgf.media-assets.enabled:false}")
    private boolean enabled;

    private final KgfMediaAssetMapper assetMapper;
    private final KgfMediaConsentMapper consentMapper;
    private final KgfMediaJobMapper jobMapper;
    private final KgfMediaAuditMapper auditMapper;
    private final KgfMediaObjectStore objectStore;
    private final KgfCourseAssetRefMapper courseAssetRefMapper;
    private final KgfCourseMapper courseMapper;
    private final TransactionTemplate tx;
    private final KgfMediaInspector inspector;
    private final ApplicationEventPublisher events;
    /** 延迟取解析器避免 profile service→asset service→resolver 构造循环；只在实际校验课程时解析。 */
    private final ObjectProvider<KgfVoiceResolver> personalVoices;

    public record SourceRetired(Long assetId, String tenantId, Long ownerId) { }

    /** 只反映配置开关；不探测数据库、对象存储或采集设备，也不代表真实链路已经验收。 */
    public record Status(boolean enabled, String reason) { }

    public Status status() {
        return new Status(enabled, enabled
            ? "真人素材功能开关已启用，上传媒体仍需校验和本人授权"
            : "真人素材功能尚未启用，暂不能采集或上传，请联系管理员");
    }

    /**
     * 上传真人媒体到私有对象存储。对象键由服务端生成；durationSeconds 只作为客户端声明。
     * 固定格式探测并完整解码成功后进入 consent_pending；失败直接返回，客户端时长不参与裁决。
     * 真实 MinIO/S3 由 KgfMediaStore 提供，单测可注入 FakeObjectStore；任何校验失败都不会写入数据库或对象存储。
     */
    public MediaAssetVo upload(String kind, String displayName, MultipartFile file, String expectedSha256,
                               Long durationSeconds) {
        requireEnabled();
        Long ownerId = requireActor();
        if (file == null || file.isEmpty()) {
            throw new ServiceException("请上传真人媒体文件");
        }
        String normalizedKind = trim(kind);
        if (!KgfMediaAsset.AVATAR.equals(normalizedKind) && !KgfMediaAsset.VOICE.equals(normalizedKind)) {
            throw new ServiceException("资产类型只支持 avatar 或 voice");
        }
        String name = trim(displayName);
        if (name.isEmpty()) {
            throw new ServiceException("请填写资产名称");
        }
        String contentType = normalizedContentType(file.getContentType());
        long maxBytes = KgfMediaAsset.VOICE.equals(normalizedKind) ? MAX_VOICE_BYTES : MAX_AVATAR_BYTES;
        if (file.getSize() <= 0 || file.getSize() > maxBytes) {
            throw new ServiceException("媒体文件过大，当前类型上限为 " + (maxBytes / (1024 * 1024)) + " MB");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new ServiceException("读取媒体文件失败");
        }
        String actualSha = sha256(bytes);
        String expected = trim(expectedSha256).toLowerCase();
        if (!expected.matches("[a-f0-9]{64}") || !MessageDigest.isEqual(actualSha.getBytes(), expected.getBytes())) {
            throw new ServiceException("文件 SHA-256 校验失败");
        }

        KgfMediaInspector.Inspection inspection = inspector.inspect(normalizedKind, contentType, bytes);
        String tenantId = effectiveTenantId();
        String objectKey = generatedObjectKey(tenantId + "/" + ownerId, contentType);
        objectStore.put(objectKey, bytes, contentType);
        KgfMediaAsset asset = new KgfMediaAsset();
        asset.setTenantId(tenantId);
        asset.setOwnerId(ownerId);
        asset.setKind(normalizedKind);
        asset.setDisplayName(name);
        asset.setObjectKey(objectKey);
        asset.setContentType(contentType);
        asset.setSha256(actualSha);
        asset.setFileSize((long) bytes.length);
        asset.setDurationSeconds(inspection.durationSeconds());
        asset.setStatus(KgfMediaAsset.CONSENT_PENDING);
        asset.setVersion(1);
        try {
            tx.executeWithoutResult(status -> {
                assetMapper.insert(asset);
                recordInspection(asset);
                audit(asset, "uploaded", null, asset.getStatus(), "upload-" + UUID.randomUUID());
            });
        } catch (RuntimeException e) {
            objectStore.deleteQuietly(objectKey);
            throw e;
        }
        return MediaAssetVo.from(asset);
    }

    /**
     * 预览最长 120 秒，且不超过授权剩余整秒。提前撤回阻止新签发；已签出的地址在短有效期内仍可能可用。
     */
    public MediaAssetPreviewVo preview(Long id) {
        KgfMediaAsset asset = requireReady(id);
        if (asset.getObjectKey() == null || asset.getObjectKey().isBlank()) {
            throw new ServiceException("真人资产对象不存在");
        }
        KgfMediaConsent consent = consentMapper.selectById(asset.getConsentId());
        if (consent == null || consent.getRevokedAt() != null) throw new ServiceException("真人资产授权已失效");
        validateConsentIdentity(asset, consent);
        Instant now = Instant.now();
        long seconds = consent.getExpiresAt() == null ? PREVIEW_TTL.toSeconds()
            : Math.min(PREVIEW_TTL.toSeconds(), Duration.between(now, consent.getExpiresAt().toInstant()).getSeconds());
        if (seconds < 1) throw new ServiceException("授权已过期或剩余时间不足 1 秒，无法预览");
        Duration ttl = Duration.ofSeconds(seconds);
        return new MediaAssetPreviewVo(objectStore.presignGet(asset.getObjectKey(), ttl), now.plus(ttl));
    }

    /** 同一课程角色只有一个槽位，锁定课程后复用该行，避免唯一键冲突。 */
    public CourseAssetRefVo bindCourseAsset(Long courseId, Long assetId, String role) {
        return bindCourseAsset(courseId, assetId, role, false);
    }

    /** 仅由个人音色确认流程调用；普通素材绑定接口不允许把任意视频作为声音角色。 */
    CourseAssetRefVo bindVoiceProfileSource(Long courseId, Long assetId) {
        return bindCourseAsset(courseId, assetId, KgfCourseAssetRef.VOICE, true);
    }

    private CourseAssetRefVo bindCourseAsset(Long courseId, Long assetId, String role, boolean allowVideoVoice) {
        requireEnabled();
        String normalizedRole = requireRole(role);
        KgfCourseAssetRef[] bound = new KgfCourseAssetRef[1];
        tx.executeWithoutResult(status -> {
            KgfCourse course = requireCourseOwned(courseId, true);
            requireEditable(course);
            KgfMediaAsset asset = requireOwned(assetId, true);
            validateReady(asset);
            if (!normalizedRole.equals(asset.getKind()) && !(allowVideoVoice && voiceFromVideo(normalizedRole, asset))) {
                throw new ServiceException("真人资产类型与课程绑定角色不一致");
            }
            KgfCourseAssetRef row = courseAssetRefMapper.selectOne(new LambdaQueryWrapper<KgfCourseAssetRef>()
                .eq(KgfCourseAssetRef::getTenantId, course.getTenantId())
                .eq(KgfCourseAssetRef::getCourseId, courseId)
                .eq(KgfCourseAssetRef::getRole, normalizedRole).last("FOR UPDATE"));
            if (row == null) {
                row = new KgfCourseAssetRef();
                row.setTenantId(course.getTenantId());
                row.setCourseId(courseId);
                row.setAssetId(asset.getId());
                row.setAssetVersion(asset.getVersion());
                row.setRole(normalizedRole);
                row.setStatus(KgfCourseAssetRef.ACTIVE);
                courseAssetRefMapper.insert(row);
            } else if (!KgfCourseAssetRef.ACTIVE.equals(row.getStatus())
                || !Objects.equals(asset.getId(), row.getAssetId())
                || !Objects.equals(asset.getVersion(), row.getAssetVersion())) {
                int updated = courseAssetRefMapper.update(null, new LambdaUpdateWrapper<KgfCourseAssetRef>()
                    .eq(KgfCourseAssetRef::getId, row.getId())
                    .eq(KgfCourseAssetRef::getTenantId, course.getTenantId())
                    .set(KgfCourseAssetRef::getAssetId, asset.getId())
                    .set(KgfCourseAssetRef::getAssetVersion, asset.getVersion())
                    .set(KgfCourseAssetRef::getStatus, KgfCourseAssetRef.ACTIVE)
                    .set(KgfCourseAssetRef::getInvalidatedAt, null)
                    .set(KgfCourseAssetRef::getUpdateTime, new Date()));
                if (updated != 1) throw new ServiceException("课程绑定已变化，请刷新后重试");
                row.setAssetId(asset.getId());
                row.setAssetVersion(asset.getVersion());
                row.setStatus(KgfCourseAssetRef.ACTIVE);
                row.setInvalidatedAt(null);
            } else {
                markCourseReferences(course, true);
                bound[0] = row;
                return;
            }
            audit(asset, "course-bound", null, KgfCourseAssetRef.ACTIVE,
                "bind-" + courseId + "-" + normalizedRole + "-" + UUID.randomUUID());
            markCourseReferences(course, true);
            bound[0] = row;
        });
        return CourseAssetRefVo.from(bound[0]);
    }

    /** 主动解绑后恢复平台默认；已发布或正在生成的课程不能修改引用。 */
    public void unbindCourseAsset(Long courseId, String role) {
        requireEnabled();
        String normalizedRole = requireRole(role);
        tx.executeWithoutResult(status -> {
            KgfCourse course = requireCourseOwned(courseId, true);
            requireEditable(course);
            LambdaQueryWrapper<KgfCourseAssetRef> slot = new LambdaQueryWrapper<KgfCourseAssetRef>()
                .eq(KgfCourseAssetRef::getTenantId, course.getTenantId())
                .eq(KgfCourseAssetRef::getCourseId, courseId)
                .eq(KgfCourseAssetRef::getRole, normalizedRole);
            KgfCourseAssetRef ref = courseAssetRefMapper.selectOne(slot);
            if (ref != null) {
                courseAssetRefMapper.delete(slot);
                KgfMediaAsset auditAsset = new KgfMediaAsset();
                auditAsset.setId(ref.getAssetId());
                auditAsset.setTenantId(course.getTenantId());
                audit(auditAsset, "course-unbound", ref.getStatus(), "unbound",
                    "unbind-" + courseId + "-" + normalizedRole + "-" + UUID.randomUUID());
            }
            long remaining = courseAssetRefMapper.selectCount(new LambdaQueryWrapper<KgfCourseAssetRef>()
                .eq(KgfCourseAssetRef::getTenantId, course.getTenantId())
                .eq(KgfCourseAssetRef::getCourseId, courseId));
            markCourseReferences(course, remaining > 0);
        });
    }

    public List<CourseAssetRefVo> courseAssets(Long courseId) {
        requireEnabled();
        KgfCourse course = requireCourseOwned(courseId, false);
        return courseRefs(course).stream().map(CourseAssetRefVo::from).toList();
    }

    /** 无引用的课程继续使用平台默认；失效引用必须重新绑定或主动解绑，不能静默跳过。 */
    public void requireReadyForCourse(Long courseId) {
        if (!enabled) {
            rejectMarkedCourseWhenDisabled(courseId == null ? null : courseMapper.selectById(courseId));
            return;
        }
        validateCourseRefs(requireCourseOwned(courseId, false), false);
    }

    /** 供匿名公开页和无登录态的管线使用，按课程持久化的租户及创建人核对全部引用。 */
    void requireReadyForStoredCourse(KgfCourse course) {
        if (!enabled) {
            rejectMarkedCourseWhenDisabled(course);
            return;
        }
        validateCourseRefs(course, false);
    }

    /** 在调用方短事务中持有课程与资产锁，直到发布状态写入结束。 */
    void requireReadyForCourseLocked(Long courseId) {
        KgfCourse course = courseMapper.selectOne(new LambdaQueryWrapper<KgfCourse>()
            .eq(KgfCourse::getId, courseId).last("FOR UPDATE"));
        if (course == null) throw new ServiceException("课程不存在");
        if (!enabled) {
            rejectMarkedCourseWhenDisabled(course);
            return;
        }
        validateCourseRefs(course, true);
    }

    /** 标记放在已有课程表中；停用功能也不能让已绑定素材的课程绕过授权检查。 */
    private void rejectMarkedCourseWhenDisabled(KgfCourse course) {
        if (course == null) throw new ServiceException("课程不存在");
        requireStoredPersonalVoice(course);
        var ext = CourseJson.readOrNull(course.getExtJson());
        if (ext != null && ext.path("mediaAssetRefsPresent").asBoolean(false)) {
            throw new ServiceException("课程仍引用真人素材，功能停用期间无法验证授权，请启用后审核或解绑");
        }
    }

    private void markCourseReferences(KgfCourse course, boolean present) {
        LambdaUpdateWrapper<KgfCourse> update = new LambdaUpdateWrapper<KgfCourse>()
            .eq(KgfCourse::getId, course.getId()).eq(KgfCourse::getTenantId, course.getTenantId())
            .set(KgfCourse::getUpdateTime, new Date());
        if (present) {
            update.setSql("ext_json = JSON_SET(JSON_REMOVE(COALESCE(ext_json, '{}'), '$.lastVoicePreview'), '$.mediaAssetRefsPresent', CAST({0} AS JSON), '$.voicePreviewConfirmed', CAST({1} AS JSON))", "true", "false");
        } else {
            update.setSql("ext_json = JSON_SET(JSON_REMOVE(COALESCE(ext_json, '{}'), '$.mediaAssetRefsPresent', '$.lastVoicePreview'), '$.voicePreviewConfirmed', CAST({0} AS JSON))", "false");
        }
        if (courseMapper.update(null, update) != 1) throw new ServiceException("课程引用标记保存失败，请刷新后重试");
    }

    private List<KgfCourseAssetRef> courseRefs(KgfCourse course) {
        if (course == null || course.getId() == null) throw new ServiceException("课程不存在");
        return courseAssetRefMapper.selectList(new LambdaQueryWrapper<KgfCourseAssetRef>()
            .eq(KgfCourseAssetRef::getCourseId, course.getId())
            .orderByAsc(KgfCourseAssetRef::getAssetId));
    }

    private void validateCourseRefs(KgfCourse course, boolean lock) {
        for (KgfCourseAssetRef ref : courseRefs(course)) {
            if (!tenantMatches(course.getTenantId(), ref.getTenantId())
                || !Objects.equals(course.getId(), ref.getCourseId())
                || !KgfCourseAssetRef.ACTIVE.equals(ref.getStatus())) {
                throw new ServiceException("课程真人资产绑定已失效，请重新绑定或主动解绑");
            }
            KgfMediaAsset asset = readAsset(ref.getAssetId(), lock);
            if (asset == null || !tenantMatches(course.getTenantId(), asset.getTenantId())
                || course.getCreateBy() == null || !course.getCreateBy().equals(asset.getOwnerId())) {
                throw new ServiceException("课程真人资产归属无效");
            }
            validateReady(asset);
            if (asset.getVersion() == null || !asset.getVersion().equals(ref.getAssetVersion())
                || (!Objects.equals(requireRole(ref.getRole()), asset.getKind()) && !voiceFromVideo(ref.getRole(), asset))) {
                throw new ServiceException("课程引用的真人资产版本或类型已变化，请重新审核");
            }
        }
        requireStoredPersonalVoice(course);
    }

    private void requireStoredPersonalVoice(KgfCourse course) {
        String selected = KgfAudioService.voiceProfileId(course);
        if (!selected.startsWith("personal:")) return;
        KgfVoiceResolver resolver = personalVoices.getObject();
        if (resolver == null) throw new ServiceException("个人音色校验尚未就绪");
        resolver.resolve(selected, "zh", course.getTenantId(), course.getCreateBy());
    }

    public MediaAssetVo create(MediaAssetBo bo) {
        requireEnabled();
        Long actorId = requireActor();
        String tenantId = effectiveTenantId();
        if (bo == null) {
            throw new ServiceException("资产参数不能为空");
        }
        String kind = trim(bo.getKind());
        if (!KgfMediaAsset.AVATAR.equals(kind) && !KgfMediaAsset.VOICE.equals(kind)) {
            throw new ServiceException("资产类型只支持 avatar 或 voice");
        }
        String contentType = trim(bo.getContentType());
        validateContentType(kind, contentType);
        String displayName = trim(bo.getDisplayName());
        if (displayName.isEmpty()) {
            throw new ServiceException("请填写资产名称");
        }
        // Legacy metadata registration keeps compatibility with the old UI, but it is deliberately not a usable media object.
        // It stays consent_pending until a real multipart upload supplies bytes, size and digest.
        String objectKey = generatedObjectKey("stub", contentType);
        String sha256 = trim(bo.getSha256());
        if (!sha256.isEmpty() && !sha256.matches("[A-Fa-f0-9]{64}")) {
            throw new ServiceException("sha256 必须是 64 位十六进制摘要");
        }

        KgfMediaAsset asset = new KgfMediaAsset();
        asset.setOwnerId(actorId);
        asset.setTenantId(tenantId);
        asset.setKind(kind);
        asset.setDisplayName(displayName);
        asset.setObjectKey(objectKey);
        asset.setContentType(contentType);
        asset.setSha256(sha256.isEmpty() ? null : sha256.toLowerCase());
        asset.setStatus(KgfMediaAsset.CONSENT_PENDING);
        asset.setVersion(1);

        tx.executeWithoutResult(status -> {
            assetMapper.insert(asset);
            audit(asset, "created", null, KgfMediaAsset.CONSENT_PENDING, "create-" + UUID.randomUUID());
        });
        return MediaAssetVo.from(asset);
    }

    public List<MediaAssetVo> list() {
        return assetMapper.selectList(ownedAssetQuery()
                .orderByDesc(KgfMediaAsset::getCreateTime))
            .stream().map(MediaAssetVo::from).toList();
    }

    public MediaAssetVo get(Long id) {
        return MediaAssetVo.from(requireOwned(id));
    }

    /**
     * 登记本人授权。只有真实对象和当前版本的完整解码证据齐全才能进入 ready；
     * legacy stub 和尚未重新校验的历史媒体会被拒绝。
     */
    public MediaAssetVo consent(Long id, MediaConsentBo bo) {
        requireEnabled();
        Long actorId = requireActor();
        if (bo == null || bo.getSubjectId() == null || !actorId.equals(bo.getSubjectId())) {
            throw new ServiceException("授权主体必须是当前登录本人");
        }
        if (bo.getExpiresAt() != null && !bo.getExpiresAt().after(new Date())) {
            throw new ServiceException("授权有效期必须晚于当前时间");
        }
        String scope = trim(bo.getScope());
        String purpose = trim(bo.getPurpose());
        String policy = trim(bo.getPolicyVersion()).isEmpty() ? POLICY_DEFAULT : trim(bo.getPolicyVersion());
        String evidence = normalizeEvidenceHash(bo.getEvidenceHash());
        if (scope.isEmpty() || purpose.isEmpty()) throw new ServiceException("授权范围和使用目的不能为空");
        MediaAssetVo[] result = new MediaAssetVo[1];
        tx.executeWithoutResult(status -> {
            KgfMediaAsset asset = requireOwned(id, true);
            if (KgfMediaAsset.READY.equals(asset.getStatus())) {
                validateReady(asset);
                KgfMediaConsent existing = consentMapper.selectById(asset.getConsentId());
                if (!scope.equals(existing.getScope()) || !purpose.equals(existing.getPurpose())
                    || !policy.equals(existing.getPolicyVersion())
                    || !Objects.equals(bo.getExpiresAt(), existing.getExpiresAt())
                    || !Objects.equals(evidence, existing.getEvidenceHash())) {
                    throw new ServiceException("授权内容与已有记录不一致，请创建新资产重新授权");
                }
                result[0] = MediaAssetVo.from(asset);
                return;
            }
            if (!KgfMediaAsset.CONSENT_PENDING.equals(asset.getStatus())) {
                throw new ServiceException("资产已撤回、已删除或尚未完成服务端校验，不能授权");
            }
            if (!hasVerifiedObject(asset) || !hasInspectionEvidence(asset)) {
                throw new ServiceException("真人资产的服务端元数据校验尚未完成");
            }
            KgfMediaConsent consent = new KgfMediaConsent();
            consent.setTenantId(asset.getTenantId());
            consent.setAssetId(asset.getId());
            consent.setSubjectId(actorId);
            consent.setScope(scope);
            consent.setPurpose(purpose);
            consent.setPolicyVersion(policy);
            consent.setExpiresAt(bo.getExpiresAt());
            consent.setEvidenceHash(evidence);
            consentMapper.insert(consent);
            Date now = new Date();
            asset.setConsentId(consent.getId());
            asset.setStatus(KgfMediaAsset.READY);
            asset.setUpdateTime(now);
            assetMapper.updateById(asset);
            audit(asset, "consented", KgfMediaAsset.CONSENT_PENDING, KgfMediaAsset.READY,
                "consent-" + consent.getId());
            result[0] = MediaAssetVo.from(asset);
        });
        return result[0];
    }

    public MediaAssetVo revoke(Long id) {
        return retire(id, KgfMediaAsset.REVOKED, "revoked");
    }

    /** 软删除立即阻断引用并保留审计；原始对象由本人通过 deleteObject 显式清理。 */
    public MediaAssetVo delete(Long id) {
        return retire(id, KgfMediaAsset.DELETED, "deleted");
    }

    private MediaAssetVo retire(Long id, String target, String action) {
        requireEnabled();
        MediaAssetVo[] result = new MediaAssetVo[1];
        SourceRetired[] retired = new SourceRetired[1];
        tx.executeWithoutResult(status -> {
            KgfMediaAsset asset = requireOwned(id, true);
            if (!target.equals(asset.getStatus())) {
                if (KgfMediaAsset.DELETED.equals(asset.getStatus())) {
                    throw new ServiceException("已删除的资产不能撤回");
                }
                String from = asset.getStatus();
                Date now = new Date();
                if (asset.getConsentId() != null) {
                    KgfMediaConsent consent = consentMapper.selectById(asset.getConsentId());
                    if (consent != null) {
                        validateConsentIdentity(asset, consent);
                        if (consent.getRevokedAt() == null) {
                            consent.setRevokedAt(now);
                            consentMapper.updateById(consent);
                        }
                    }
                }
                asset.setStatus(target);
                asset.setUpdateTime(now);
                assetMapper.updateById(asset);
                invalidateCourseRefs(asset.getId(), now);
                audit(asset, action, from, target, action + "-" + asset.getId());
            }
            result[0] = MediaAssetVo.from(asset);
            retired[0] = new SourceRetired(asset.getId(), asset.getTenantId(), asset.getOwnerId());
        });
        events.publishEvent(retired[0]);
        return result[0];
    }

    /** 历史 processing / 校验失败的对象由本人重试；读取与解码在数据库事务外执行。 */
    public MediaAssetVo retry(Long id) {
        KgfMediaAsset snapshot = requireOwned(id);
        requireRetryAllowed(snapshot);
        if (!hasVerifiedObject(snapshot)) throw new ServiceException("资产没有可重新校验的原始对象，请重新上传");
        Integer version = snapshot.getVersion();
        String key = snapshot.getObjectKey();
        String digest = snapshot.getSha256();
        KgfMediaInspector.Inspection inspection;
        try {
            byte[] bytes = objectStore.get(key);
            if (bytes == null || !digest.equals(sha256(bytes)) || snapshot.getFileSize() != bytes.length) {
                throw new ServiceException("原始媒体摘要或大小已变化，请重新上传");
            }
            inspection = inspector.inspect(snapshot.getKind(), snapshot.getContentType(), bytes);
        } catch (RuntimeException failure) {
            tx.executeWithoutResult(status -> {
                KgfMediaAsset latest = requireOwned(id, true);
                requireSameObject(latest, version, key, digest);
                requireRetryAllowed(latest);
                String from = latest.getStatus();
                latest.setStatus(KgfMediaAsset.FAILED);
                assetMapper.updateById(latest);
                invalidateCourseRefs(id, new Date());
                recordInspectionJob(latest, "failed", "inspection_failed");
                audit(latest, "inspection-failed", from, KgfMediaAsset.FAILED, "inspection-failed-" + UUID.randomUUID());
            });
            if (failure instanceof ServiceException business) throw business;
            throw new ServiceException("读取或校验媒体失败，原始对象已保留，可重试");
        }
        MediaAssetVo[] result = new MediaAssetVo[1];
        tx.executeWithoutResult(status -> {
            KgfMediaAsset latest = requireOwned(id, true);
            requireSameObject(latest, version, key, digest);
            requireRetryAllowed(latest);
            String from = latest.getStatus();
            latest.setDurationSeconds(inspection.durationSeconds());
            if (!KgfMediaAsset.READY.equals(from)) latest.setStatus(KgfMediaAsset.CONSENT_PENDING);
            assetMapper.updateById(latest);
            recordInspection(latest);
            audit(latest, "inspection-retried", from, latest.getStatus(), "retry-" + UUID.randomUUID());
            result[0] = MediaAssetVo.from(latest);
        });
        return result[0];
    }

    /** 显式清理已软删除的对象；存储失败保留对象键，下一次请求可以安全重试。 */
    public MediaAssetVo deleteObject(Long id) {
        requireEnabled();
        MediaAssetVo[] result = new MediaAssetVo[1];
        tx.executeWithoutResult(status -> {
            KgfMediaAsset asset = requireOwned(id, true);
            if (!KgfMediaAsset.DELETED.equals(asset.getStatus())) throw new ServiceException("请先软删除资产，再清理原始对象");
            String key = asset.getObjectKey();
            if (key != null && !key.isBlank()) {
                try {
                    objectStore.delete(key);
                } catch (RuntimeException failure) {
                    throw new ServiceException("原始对象清理失败，已保留清理记录，请重试");
                }
                asset.setObjectKey("");
                assetMapper.updateById(asset);
                audit(asset, "object-deleted", KgfMediaAsset.DELETED, KgfMediaAsset.DELETED,
                    "object-deleted-" + id + "-" + asset.getVersion());
            }
            result[0] = MediaAssetVo.from(asset);
        });
        return result[0];
    }

    private void requireRetryAllowed(KgfMediaAsset asset) {
        if (KgfMediaAsset.REVOKED.equals(asset.getStatus()) || KgfMediaAsset.DELETED.equals(asset.getStatus())) {
            throw new ServiceException("已撤回或已删除的资产不能重新校验");
        }
        if (asset.getConsentId() != null) {
            KgfMediaConsent consent = consentMapper.selectById(asset.getConsentId());
            if (consent == null) throw new ServiceException("资产授权记录不存在");
            validateConsentIdentity(asset, consent);
            if (consent.getRevokedAt() != null || (consent.getExpiresAt() != null && !consent.getExpiresAt().after(new Date()))) {
                throw new ServiceException("授权已撤回或过期，请重新上传并授权");
            }
        }
    }

    private static void requireSameObject(KgfMediaAsset asset, Integer version, String key, String digest) {
        if (!Objects.equals(version, asset.getVersion()) || !Objects.equals(key, asset.getObjectKey())
            || !Objects.equals(digest, asset.getSha256())) {
            throw new ServiceException("资产版本或对象已变化，请刷新后重试");
        }
    }

    private boolean hasInspectionEvidence(KgfMediaAsset asset) {
        return auditMapper.selectCount(new LambdaQueryWrapper<KgfMediaAudit>()
            .eq(KgfMediaAudit::getTenantId, asset.getTenantId())
            .eq(KgfMediaAudit::getAssetId, asset.getId())
            .eq(KgfMediaAudit::getAction, "inspected")
            .eq(KgfMediaAudit::getIdempotencyKey, inspectionKey(asset))) > 0
            && jobMapper.selectCount(new LambdaQueryWrapper<KgfMediaJob>()
                .eq(KgfMediaJob::getTenantId, asset.getTenantId())
                .eq(KgfMediaJob::getAssetId, asset.getId())
                .eq(KgfMediaJob::getAssetVersion, asset.getVersion())
                .eq(KgfMediaJob::getProvider, INSPECTION_PROVIDER)
                .eq(KgfMediaJob::getStage, "inspection")
                .eq(KgfMediaJob::getStatus, "completed")) > 0;
    }

    private static String inspectionKey(KgfMediaAsset asset) {
        return "inspect-v1-" + asset.getId() + "-" + asset.getVersion() + "-" + asset.getSha256();
    }

    private void recordInspection(KgfMediaAsset asset) {
        if (hasInspectionEvidence(asset)) return;
        recordInspectionJob(asset, "completed", null);
        audit(asset, "inspected", null, asset.getStatus(), inspectionKey(asset));
    }

    private void recordInspectionJob(KgfMediaAsset asset, String status, String errorCode) {
        KgfMediaJob job = new KgfMediaJob();
        job.setTenantId(asset.getTenantId());
        job.setAssetId(asset.getId());
        job.setAssetVersion(asset.getVersion());
        job.setProvider(INSPECTION_PROVIDER);
        job.setStage("inspection");
        job.setStatus(status);
        job.setErrorCode(errorCode);
        job.setRetryCount(0);
        job.setStartedAt(new Date());
        job.setFinishedAt(new Date());
        jobMapper.insert(job);
    }

    public List<MediaAuditVo> audit(Long id) {
        requireOwned(id);
        return auditMapper.selectList(new LambdaQueryWrapper<KgfMediaAudit>()
                .eq(KgfMediaAudit::getAssetId, id)
                .orderByAsc(KgfMediaAudit::getCreateTime))
            .stream().map(MediaAuditVo::from).toList();
    }

    /** 创作者请求要求当前本人身份；匿名公开页通过持久化课程归属校验。 */
    public KgfMediaAsset requireReady(Long id) {
        KgfMediaAsset asset = requireOwned(id);
        validateReady(asset);
        return asset;
    }

    /** 后台任务按持久化归属读取；不能依赖工作线程中的 LoginHelper。 */
    public KgfMediaAsset requireReadyForOwner(Long id, String tenantId, Long ownerId) {
        requireEnabled();
        KgfMediaAsset asset = readAsset(id, false);
        if (asset == null || !courseAccessAllowed(tenantId, ownerId, asset.getTenantId(), asset.getOwnerId())) {
            throw new ServiceException("无权使用该声音源素材");
        }
        validateReady(asset);
        return asset;
    }

    private static boolean voiceFromVideo(String role, KgfMediaAsset asset) {
        return KgfCourseAssetRef.VOICE.equals(role) && KgfMediaAsset.AVATAR.equals(asset.getKind())
            && asset.getContentType() != null && asset.getContentType().startsWith("video/");
    }

    private void validateReady(KgfMediaAsset asset) {
        if (!KgfMediaAsset.READY.equals(asset.getStatus())) throw new ServiceException("真人资产尚未通过授权审核");
        if (asset.getConsentId() == null) throw new ServiceException("真人资产缺少授权记录");
        KgfMediaConsent consent = consentMapper.selectById(asset.getConsentId());
        if (consent == null) throw new ServiceException("真人资产缺少授权记录");
        validateConsentIdentity(asset, consent);
        if (consent.getRevokedAt() != null
            || (consent.getExpiresAt() != null && !consent.getExpiresAt().after(new Date()))) {
            throw new ServiceException("真人资产授权已撤回或过期");
        }
        if (!hasVerifiedObject(asset)) throw new ServiceException("真人资产缺少已校验的私有对象");
        if (!hasInspectionEvidence(asset)) throw new ServiceException("媒体尚未完成服务端解码校验，请重新校验素材");
    }

    private void validateConsentIdentity(KgfMediaAsset asset, KgfMediaConsent consent) {
        if (!Objects.equals(asset.getId(), consent.getAssetId())
            || !tenantMatches(asset.getTenantId(), consent.getTenantId())
            || asset.getOwnerId() == null || !asset.getOwnerId().equals(consent.getSubjectId())) {
            throw new ServiceException("真人资产授权记录归属无效");
        }
    }

    private KgfMediaAsset requireOwned(Long id) {
        return requireOwned(id, false);
    }

    private KgfMediaAsset requireOwned(Long id, boolean lock) {
        requireEnabled();
        Long actorId = requireActor();
        String tenantId = effectiveTenantId();
        KgfMediaAsset asset = readAsset(id, lock);
        if (asset == null) throw new ServiceException("真人资产不存在");
        if (!tenantMatches(tenantId, asset.getTenantId())) throw new ServiceException("无权访问其他租户的真人资产");
        if (!actorId.equals(asset.getOwnerId())) throw new ServiceException("无权访问此真人资产");
        return asset;
    }

    private KgfMediaAsset readAsset(Long id, boolean lock) {
        if (id == null || id <= 0) return null;
        return lock ? assetMapper.selectOne(new LambdaQueryWrapper<KgfMediaAsset>()
            .eq(KgfMediaAsset::getId, id).last("FOR UPDATE")) : assetMapper.selectById(id);
    }

    private LambdaQueryWrapper<KgfMediaAsset> ownedAssetQuery() {
        requireEnabled();
        return new LambdaQueryWrapper<KgfMediaAsset>()
            .eq(KgfMediaAsset::getTenantId, effectiveTenantId())
            .eq(KgfMediaAsset::getOwnerId, requireActor());
    }

    private KgfCourse requireCourseOwned(Long courseId, boolean lock) {
        if (courseId == null || courseId <= 0) throw new ServiceException("课程 ID 无效");
        Long actorId = requireActor();
        String tenantId = effectiveTenantId();
        KgfCourse course = lock ? courseMapper.selectOne(new LambdaQueryWrapper<KgfCourse>()
            .eq(KgfCourse::getId, courseId).last("FOR UPDATE")) : courseMapper.selectById(courseId);
        if (course == null) throw new ServiceException("课程不存在");
        if (!courseAccessAllowed(tenantId, actorId, course.getTenantId(), course.getCreateBy())) {
            throw new ServiceException("无权访问此课程的真人资产绑定");
        }
        return course;
    }

    private static void requireEditable(KgfCourse course) {
        if (!KgfCourse.REVIEW.equals(course.getStatus()) && !KgfCourse.FAILED.equals(course.getStatus())) {
            throw new ServiceException("仅待审核或失败的课程允许修改真人资产绑定");
        }
    }

    private static String requireRole(String role) {
        String value = trim(role).toLowerCase();
        if (!KgfCourseAssetRef.AVATAR.equals(value) && !KgfCourseAssetRef.VOICE.equals(value)) {
            throw new ServiceException("绑定角色只支持 avatar 或 voice");
        }
        return value;
    }

    private static Long requireActor() {
        Long actorId = LoginHelper.getUserId();
        if (actorId == null || actorId <= 0) throw new ServiceException("缺少登录用户上下文");
        return actorId;
    }

    private void requireEnabled() {
        if (!enabled) throw new ServiceException("真人资产功能尚未启用，请先完成数据库迁移与功能配置");
    }

    static boolean courseAccessAllowed(String currentTenantId, Long currentOwnerId,
                                       String courseTenantId, Long courseOwnerId) {
        return tenantMatches(currentTenantId, courseTenantId)
            && currentOwnerId != null && courseOwnerId != null && currentOwnerId.equals(courseOwnerId);
    }

    private void audit(KgfMediaAsset asset, String action, String from, String to, String idempotencyKey) {
        KgfMediaAudit row = new KgfMediaAudit();
        row.setTenantId(asset.getTenantId());
        row.setAssetId(asset.getId());
        row.setAction(action);
        row.setActorId(LoginHelper.getUserId());
        row.setFromStatus(from);
        row.setToStatus(to);
        row.setIdempotencyKey(idempotencyKey);
        auditMapper.insert(row);
    }

    private void invalidateCourseRefs(Long assetId, Date when) {
        courseAssetRefMapper.update(null, new LambdaUpdateWrapper<KgfCourseAssetRef>()
            .eq(KgfCourseAssetRef::getAssetId, assetId)
            .eq(KgfCourseAssetRef::getStatus, KgfCourseAssetRef.ACTIVE)
            .set(KgfCourseAssetRef::getStatus, KgfCourseAssetRef.INVALIDATED)
            .set(KgfCourseAssetRef::getInvalidatedAt, when)
            .set(KgfCourseAssetRef::getUpdateTime, when));
    }

    static boolean tenantMatches(String currentTenantId, String assetTenantId) {
        return currentTenantId != null && !currentTenantId.isBlank()
            && assetTenantId != null && !assetTenantId.isBlank()
            && currentTenantId.equals(assetTenantId);
    }

    private static String effectiveTenantId() {
        String tenantId = org.dromara.common.tenant.helper.TenantHelper.getTenantId();
        if ((tenantId == null || tenantId.isBlank()) && org.dromara.common.tenant.helper.TenantHelper.isEnable()) {
            throw new ServiceException("缺少租户上下文");
        }
        return tenantId == null || tenantId.isBlank() ? "000000" : tenantId;
    }

    private static String normalizedContentType(String raw) {
        String type = trim(raw).toLowerCase();
        int semicolon = type.indexOf(';');
        return semicolon < 0 ? type : type.substring(0, semicolon).trim();
    }

    private static boolean hasVerifiedObject(KgfMediaAsset asset) {
        return asset != null && asset.getObjectKey() != null && !asset.getObjectKey().isBlank()
            && asset.getObjectKey().startsWith("kgf/media-assets/")
            && !asset.getObjectKey().contains("/stub/")
            && asset.getFileSize() != null && asset.getFileSize() > 0
            && asset.getSha256() != null && asset.getSha256().matches("[A-Fa-f0-9]{64}");
    }

    private static String sha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder out = new StringBuilder(64);
            for (byte b : digest) out.append(String.format("%02x", b));
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static String extension(String contentType) {
        return switch (contentType) {
            case "image/jpeg" -> "jpg";
            case "image/png" -> "png";
            case "image/webp" -> "webp";
            case "audio/wav", "audio/x-wav" -> "wav";
            case "audio/mpeg" -> "mp3";
            case "audio/ogg" -> "ogg";
            case "audio/webm", "video/webm" -> "webm";
            case "audio/mp4", "video/mp4" -> "mp4";
            case "video/quicktime" -> "mov";
            default -> "bin";
        };
    }

    private static String generatedObjectKey(String scope, String contentType) {
        return "kgf/media-assets/" + scope + "/" + UUID.randomUUID().toString().replace("-", "") + "." + extension(contentType);
    }

    private static void validateContentType(String kind, String contentType) {
        if (contentType.isEmpty()) {
            throw new ServiceException("contentType 不能为空");
        }
        if (KgfMediaAsset.VOICE.equals(kind) && !contentType.toLowerCase().startsWith("audio/")) {
            throw new ServiceException("voice 资产必须是音频类型");
        }
        if (KgfMediaAsset.AVATAR.equals(kind)
            && !contentType.toLowerCase().startsWith("image/")
            && !contentType.toLowerCase().startsWith("video/")) {
            throw new ServiceException("avatar 资产必须是图片或视频类型");
        }
    }

    private static String normalizeEvidenceHash(String raw) {
        String value = trim(raw);
        if (!value.isEmpty() && !value.matches("[A-Fa-f0-9]{64}")) {
            throw new ServiceException("evidenceHash 必须是 64 位十六进制摘要");
        }
        return value.isEmpty() ? null : value.toLowerCase();
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
