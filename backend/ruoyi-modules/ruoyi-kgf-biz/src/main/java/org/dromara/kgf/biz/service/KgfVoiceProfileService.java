package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.ai.minimax.AiApiException;
import org.dromara.kgf.ai.minimax.VoiceCloneClient;
import org.dromara.kgf.biz.config.KgfVoiceCloneProperties;
import org.dromara.kgf.biz.domain.*;
import org.dromara.kgf.biz.domain.bo.VoiceProfileBo;
import org.dromara.kgf.biz.domain.vo.VoiceProfileVo;
import org.dromara.kgf.biz.mapper.*;
import org.dromara.kgf.biz.support.LedgerCrypto;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** 本人音色的持久工作流；外部调用均位于短事务之外，结果不明永不自动重建。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KgfVoiceProfileService {
    public static final String CONSENT_POLICY_VERSION = "kgf-minimax-voice-clone-v1";
    public static final String CONSENT_STATEMENT = "我同意将本次已授权素材中的原始声音提交给 MiniMax，用于复刻本人音色并合成本人课程语音。"
        + "该操作可能产生供应商费用；撤回会立即禁止本平台继续使用，云端音色与上传文件的清理结果单独记录，不能保证已生成或已分发内容被追回。";
    private static final Set<String> RUNNING = Set.of("queued", "uploading", "cloning");
    private static final String MINIMAX_REAL_NAME_REQUIRED = "上次复刻请求未通过 MiniMax 实名认证检查（2038）。"
        + "请确认当前 API Key 所属账号已完成实名认证，再继续原任务；素材已保留，无需重新上传。";
    private static final String MINIMAX_PLAN_NOT_SUPPORTED = "上次复刻请求被当前订阅套餐拒绝（2061）。"
        + "请配置同一MiniMax账号下支持复刻的普通按量API Key；素材和任务已保留，无需重新上传。";
    private static final String LOCAL_MEDIA_BUSY = "LOCAL_MEDIA_BUSY";
    private static final String LOCAL_MEDIA_BUSY_MESSAGE = "本地媒体处理暂时繁忙，本次尚未向 MiniMax 外传声音。请稍后继续原任务，只执行未完成的准备与复刻步骤。";
    private final KgfVoiceProfileMapper profiles;
    private final KgfMediaAssetService assets;
    private final KgfMediaObjectStore store;
    private final VoiceCloneClient client;
    private final VoiceCloneAudioPreparer preparer;
    private final KgfVoiceProfileAvailability availability;
    private final KgfVoiceCloneProperties properties;
    private final KgfMediaJobMapper jobs;
    private final KgfMediaAuditMapper audits;
    private final KgfCourseAssetRefMapper refs;
    private final KgfCourseMapper courses;
    private final KgfPipelineRunner runner;
    private final TransactionTemplate tx;
    private final AtomicInteger inFlight = new AtomicInteger();
    private final Set<Long> runningTasks = ConcurrentHashMap.newKeySet();
    private final Set<Long> cleaning = ConcurrentHashMap.newKeySet();

    public KgfVoiceProfileAvailability.Capabilities capabilities() { return availability.capabilities(); }

    public List<VoiceProfileVo> list() {
        Long owner = actor();
        if (!properties.isEnabled() || !availability.hasSchema()) return List.of();
        return profiles.listOwned(tenant(), owner).stream().map(this::view).toList();
    }

    public VoiceProfileVo get(Long id) {
        requireSchema();
        return view(owned(id, tenant(), actor()));
    }

    public VoiceProfileVo create(VoiceProfileBo request) {
        validateRequest(request);
        String tenant = tenant();
        Long owner = actor();
        if (properties.isEnabled() && availability.hasSchema()) {
            KgfVoiceProfile original = profiles.findRequest(tenant, owner, request.getRequestId());
            if (original != null) { requireSameRequest(original, request); return view(original); }
        }
        var cap = capabilities();
        if (!cap.available()) throw new ServiceException(cap.reason());
        KgfVoiceProfile[] result = new KgfVoiceProfile[1];
        boolean[] reserved = {false};
        try {
            tx.executeWithoutResult(status -> {
                if (!owner.equals(profiles.lockOwner(tenant, owner))) throw new ServiceException("未找到当前账户");
                KgfVoiceProfile previous = profiles.findRequest(tenant, owner, request.getRequestId());
                if (previous != null) {
                    requireSameRequest(previous, request);
                    result[0] = previous;
                    return;
                }
                KgfMediaAsset source = assets.requireReadyForOwner(request.getAssetId(), tenant, owner);
                requireAudioSource(source);
                if (!Objects.equals(source.getVersion(), request.getAssetVersion())) {
                    throw new ServiceException("源素材版本已变化，请刷新素材并重新确认外传授权");
                }
                previous = profiles.findSource(tenant, owner, source.getId(), source.getVersion());
                if (previous != null) { result[0] = previous; return; }
                Date day = Date.from(LocalDate.now(ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC));
                if (profiles.countToday(tenant, owner, day) >= properties.dailyLimit()) {
                    throw new ServiceException("今日声音复刻提交次数已达上限（按 UTC 日期统计）");
                }
                if (profiles.countActive(tenant, owner, new Date()) >= properties.concurrentLimit()) {
                    throw new ServiceException("已有声音复刻任务处理中，请等待原任务完成");
                }
                if (inFlight.incrementAndGet() > properties.concurrentLimit()) {
                    inFlight.decrementAndGet();
                    throw new ServiceException("声音复刻服务繁忙，请稍后重试");
                }
                reserved[0] = true;
                KgfVoiceProfile p = new KgfVoiceProfile();
                p.setTenantId(tenant); p.setOwnerId(owner); p.setAssetId(source.getId()); p.setAssetVersion(source.getVersion());
                p.setConsentId(source.getConsentId()); p.setLabel(request.getLabel().trim()); p.setProvider("minimax");
                p.setRequestId(request.getRequestId()); p.setStatus("queued"); p.setCleanupStatus("not_required");
                p.setConsentPolicyVersion(CONSENT_POLICY_VERSION); p.setExternalConsentedAt(new Date());
                p.setConsentEvidenceHash(LedgerCrypto.sha256Hex(CONSENT_STATEMENT + "|" + tenant + "|" + owner + "|"
                    + source.getId() + "|" + source.getVersion() + "|" + source.getConsentId() + "|" + request.getRequestId()));
                p.setProviderVoiceId("KgfClone" + UUID.randomUUID().toString().replace("-", ""));
                p.setCloneSubmitted(false); p.setLeaseExpiresAt(Date.from(Instant.now().plusSeconds(600)));
                p.setCreateBy(owner); p.setCreateTime(new Date());
                if (profiles.insert(p) != 1) throw new ServiceException("声音任务创建失败");
                KgfMediaJob job = new KgfMediaJob();
                job.setTenantId(tenant); job.setAssetId(source.getId()); job.setAssetVersion(source.getVersion());
                job.setProvider("minimax"); job.setStage("voice_clone"); job.setStatus("queued"); job.setRetryCount(0);
                job.setCreateBy(owner); job.setCreateTime(new Date());
                if (jobs.insert(job) != 1) throw new ServiceException("声音任务记录创建失败");
                p.setJobId(job.getId()); save(p); audit(p, "voice-profile-created"); result[0] = p;
            });
        } catch (RuntimeException failure) {
            if (reserved[0]) inFlight.decrementAndGet();
            throw failure;
        }
        if (reserved[0]) {
            KgfVoiceProfile created = result[0];
            runningTasks.add(created.getId());
            try {
                runner.submit(() -> TenantHelper.dynamic(tenant, () -> process(created.getId(), tenant, owner)));
            } catch (RuntimeException failure) {
                fail(created, failure, false);
                runningTasks.remove(created.getId());
                inFlight.decrementAndGet();
            }
        }
        return view(owned(result[0].getId(), tenant, owner));
    }

    /** 仅续作明确的实名拒绝或尚未外传的本地繁忙；保留原档案、音色 ID 和尝试记录。 */
    public VoiceProfileVo retry(Long id) {
        requireSchema();
        if (!properties.isEnabled()) throw new ServiceException("个人声音复刻功能已停用");
        String tenant = tenant(); Long owner = actor();
        KgfVoiceProfile task = owned(id, tenant, owner);
        boolean[] reserved = {false};
        int[] attempt = {0};
        boolean[] localPrepare = {false};
        try {
            tx.executeWithoutResult(status -> {
                if (!owner.equals(profiles.lockOwner(tenant, owner))) throw new ServiceException("未找到当前账户");
                KgfVoiceProfile p = locked(task);
                if (RUNNING.contains(p.getStatus()) || "ready".equals(p.getStatus()) || runningTasks.contains(id)) return;
                if (!isRetryableFailure(p) || activeLease(p)) throw new ServiceException("此任务不能重试，请核对当前状态");
                localPrepare[0] = isLocalBusyFailure(p);
                requireRetryEvidence(p, localPrepare[0]);
                if (profiles.countActive(tenant, owner, new Date()) >= properties.concurrentLimit()) {
                    throw new ServiceException("已有声音复刻任务处理中，请等待原任务完成");
                }
                if (inFlight.incrementAndGet() > properties.concurrentLimit()) {
                    inFlight.decrementAndGet(); throw new ServiceException("声音复刻服务繁忙，请稍后重试");
                }
                reserved[0] = true;
                attempt[0] = retryJob(p);
                p.setStatus(localPrepare[0] ? "queued" : "cloning"); p.setErrorCode("");
                p.setErrorMessage(localPrepare[0] ? "正在继续原任务，准备尚未上传的声音" : "正在继续原声音任务，复用已上传的原音文件");
                p.setLeaseExpiresAt(Date.from(Instant.now().plusSeconds(600))); save(p);
                audit(p, "voice-profile-retry", "voice-profile-retry-" + p.getId() + "-" + attempt[0]);
            });
        } catch (RuntimeException failure) {
            if (reserved[0]) inFlight.decrementAndGet();
            throw failure;
        }
        if (reserved[0]) {
            runningTasks.add(id);
            try {
                runner.submit(() -> TenantHelper.dynamic(tenant, () -> {
                    if (localPrepare[0]) process(id, tenant, owner, attempt[0]);
                    else retryClone(task, attempt[0]);
                }));
            } catch (RuntimeException failure) {
                try {
                    tx.executeWithoutResult(status -> {
                        KgfVoiceProfile p = locked(task);
                        if ((localPrepare[0] ? "queued" : "cloning").equals(p.getStatus()) && matchesAttempt(p, attempt[0])) {
                            String code = localPrepare[0] ? LOCAL_MEDIA_BUSY : "2038";
                            p.setStatus("failed"); p.setErrorCode(code);
                            p.setErrorMessage(localPrepare[0] ? LOCAL_MEDIA_BUSY_MESSAGE : MINIMAX_REAL_NAME_REQUIRED);
                            save(p); job(p, "failed", code);
                        }
                    });
                } finally { finishTask(task, attempt[0]); }
                throw new ServiceException("任务暂未排入队列，未重新提交云端；请稍后再次继续原任务");
            }
        }
        return view(owned(id, tenant, owner));
    }

    private void retryClone(KgfVoiceProfile task, int attempt) {
        boolean[] proceed = {false};
        boolean attempted = false;
        try {
            tx.executeWithoutResult(status -> {
                KgfVoiceProfile p = locked(task);
                if (!"cloning".equals(p.getStatus()) || !matchesAttempt(p, attempt)) return;
                if (!activeLease(p)) throw new ServiceException("原任务租约已过期，请核对原任务");
                requireRetryEvidence(p);
                proceed[0] = true;
            });
            if (!proceed[0]) return;
            attempted = true;
            client.cloneVoice(task.getProviderFileId(), task.getProviderVoiceId());
            complete(task, attempt);
        } catch (RuntimeException failure) { fail(task, failure, attempted, attempt); }
        finally { finishTask(task, attempt); }
    }

    private int retryJob(KgfVoiceProfile p) {
        KgfMediaJob job = jobs.selectById(p.getJobId());
        if (job == null || !Objects.equals(job.getTenantId(), p.getTenantId())
            || !Objects.equals(job.getAssetId(), p.getAssetId()) || !Objects.equals(job.getAssetVersion(), p.getAssetVersion())
            || !"minimax".equals(job.getProvider()) || !"voice_clone".equals(job.getStage())) {
            throw new ServiceException("原任务记录不完整，请联系管理员核对");
        }
        int previous = job.getRetryCount() == null ? 0 : job.getRetryCount();
        if (previous < 0 || previous == Integer.MAX_VALUE) throw new ServiceException("原任务尝试次数异常，请联系管理员核对");
        job.setRetryCount(previous + 1);
        if (jobs.update(null, new LambdaUpdateWrapper<KgfMediaJob>().eq(KgfMediaJob::getId, job.getId())
            .eq(KgfMediaJob::getTenantId, p.getTenantId()).set(KgfMediaJob::getRetryCount, job.getRetryCount())
            .set(KgfMediaJob::getStatus, "processing").set(KgfMediaJob::getErrorCode, "")
            .set(KgfMediaJob::getStartedAt, new Date()).set(KgfMediaJob::getFinishedAt, null)
            .set(KgfMediaJob::getUpdateTime, new Date())) != 1) throw new ServiceException("原任务尝试记录保存失败");
        return job.getRetryCount();
    }

    private void requireRetryEvidence(KgfVoiceProfile p) {
        requireRetryEvidence(p, false);
    }

    private void requireRetryEvidence(KgfVoiceProfile p, boolean localPrepare) {
        if (!properties.isEnabled()) throw new ServiceException("个人声音复刻功能已停用");
        boolean validStage = localPrepare
            ? p.getProviderFileId() == null && Boolean.FALSE.equals(p.getCloneSubmitted())
            : p.getProviderFileId() != null && p.getProviderFileId() > 0 && Boolean.TRUE.equals(p.getCloneSubmitted());
        if (!"minimax".equals(p.getProvider()) || !validStage
            || p.getProviderVoiceId() == null || p.getProviderVoiceId().isBlank() || p.getJobId() == null || p.getRevokedAt() != null
            || p.getProviderFileDeletedAt() != null || p.getProviderVoiceDeletedAt() != null
            || !"not_required".equals(p.getCleanupStatus())) throw new ServiceException("原任务资源已清理、已停用或记录不完整，不能重试");
        String evidence = LedgerCrypto.sha256Hex(CONSENT_STATEMENT + "|" + p.getTenantId() + "|" + p.getOwnerId() + "|"
            + p.getAssetId() + "|" + p.getAssetVersion() + "|" + p.getConsentId() + "|" + p.getRequestId());
        if (p.getExternalConsentedAt() == null || !CONSENT_POLICY_VERSION.equals(p.getConsentPolicyVersion())
            || !Objects.equals(evidence, p.getConsentEvidenceHash())) throw new ServiceException("原任务的外传授权无效，请重新核对授权");
        validSource(p);
    }

    private void process(Long id, String tenant, Long owner) {
        process(id, tenant, owner, 0);
    }

    private void process(Long id, String tenant, Long owner, int attempt) {
        KgfVoiceProfile snapshot = null;
        boolean externalAttempted = false;
        try {
            snapshot = owned(id, tenant, owner);
            if (!"queued".equals(snapshot.getStatus()) || !matchesAttempt(snapshot, attempt)) return;
            if (!activeLease(snapshot)) throw new ServiceException("原任务租约已过期，请核对原任务");
            requireRetryEvidence(snapshot, true);
            KgfMediaAsset source = validSource(snapshot);
            byte[] original = store.get(source.getObjectKey());
            if (original == null || !Objects.equals(source.getFileSize(), (long) original.length)
                || !Objects.equals(source.getSha256(), LedgerCrypto.sha256Hex(original))) {
                throw new ServiceException("声音源文件摘要或大小已变化，请重新上传并授权");
            }
            var audio = preparer.prepare(source, original);
            if (!beginStage(snapshot, "queued", "uploading", false, attempt)) return;
            externalAttempted = true;
            long fileId = client.uploadCloneAudio(audio.bytes(), audio.contentType());
            KgfVoiceProfile task = snapshot;
            tx.executeWithoutResult(status -> {
                KgfVoiceProfile latest = locked(task);
                if (!matchesAttempt(latest, attempt)) return;
                latest.setProviderFileId(fileId);
                if ("revoked".equals(latest.getStatus())) latest.setCleanupStatus("pending");
                save(latest);
            });
            if (!beginStage(snapshot, "uploading", "cloning", true, attempt)) return;
            client.cloneVoice(fileId, snapshot.getProviderVoiceId());
            complete(snapshot, attempt);
        } catch (RuntimeException failure) {
            if (snapshot != null) fail(snapshot, failure, externalAttempted, attempt);
        } finally {
            if (snapshot != null) finishTask(snapshot, attempt);
            else { runningTasks.remove(id); inFlight.decrementAndGet(); }
        }
    }

    private void finishTask(KgfVoiceProfile task, int attempt) {
        try {
            tx.executeWithoutResult(status -> {
                KgfVoiceProfile p = locked(task);
                if (matchesAttempt(p, attempt)) { p.setLeaseExpiresAt(new Date(0)); save(p); }
            });
        } catch (RuntimeException failure) { log.warn("声音任务租约未能结束，按原任务核对"); }
        finally { runningTasks.remove(task.getId()); inFlight.decrementAndGet(); }
        try { invalidateBindingsIfRevoked(task); }
        finally { scheduleCleanup(task.getId(), task.getTenantId(), task.getOwnerId()); }
    }

    private boolean beginStage(KgfVoiceProfile task, String expected, String stage, boolean submittingClone, int attempt) {
        boolean[] proceed = {false};
        tx.executeWithoutResult(status -> {
            KgfVoiceProfile p = locked(task);
            if (!expected.equals(p.getStatus()) || !matchesAttempt(p, attempt)) return;
            if (!activeLease(p) || !properties.isEnabled()) throw new ServiceException("原任务租约已过期或功能已停用，请核对原任务");
            try { validSource(p); } catch (ServiceException invalid) { disable(p, "源素材授权或版本已失效"); return; }
            p.setStatus(stage);
            if (submittingClone) p.setCloneSubmitted(true);
            save(p); job(p, "processing", null); proceed[0] = true;
        });
        return proceed[0];
    }

    private void complete(KgfVoiceProfile task) {
        complete(task, null);
    }

    private void complete(KgfVoiceProfile task, Integer attempt) {
        tx.executeWithoutResult(status -> {
            KgfVoiceProfile p = locked(task);
            if (attempt != null && !matchesAttempt(p, attempt)) return;
            if ("revoked".equals(p.getStatus())) return;
            try { validSource(p); } catch (ServiceException invalid) { disable(p, "完成前源素材授权或版本已失效"); return; }
            p.setStatus("ready"); p.setErrorCode(""); p.setErrorMessage("");
            p.setLeaseExpiresAt(new Date(0));
            save(p); job(p, "completed", null); audit(p, "voice-profile-ready");
        });
    }

    private void fail(KgfVoiceProfile task, RuntimeException failure, boolean externalAttempted) {
        fail(task, failure, externalAttempted, 0);
    }

    private void fail(KgfVoiceProfile task, RuntimeException failure, boolean externalAttempted, int attempt) {
        try {
            tx.executeWithoutResult(status -> {
                KgfVoiceProfile p = locked(task);
                if (!matchesAttempt(p, attempt)) return;
                if ("revoked".equals(p.getStatus()) || "ready".equals(p.getStatus())) return;
                boolean unknown = externalAttempted && ambiguous(failure);
                p.setStatus(unknown ? "unknown" : "failed");
                p.setLeaseExpiresAt(new Date(0));
                boolean localBusy = !externalAttempted && failure instanceof ServiceException busy && Integer.valueOf(503).equals(busy.getCode())
                    && p.getProviderFileId() == null && Boolean.FALSE.equals(p.getCloneSubmitted());
                String code = localBusy ? LOCAL_MEDIA_BUSY : failure instanceof AiApiException api ? api.getCode() : "LOCAL_FAILURE";
                // 供应商返回值不能冒充已证明“尚未外传”的本地恢复标记。
                if (!localBusy && LOCAL_MEDIA_BUSY.equals(code)) code = "PROVIDER_ERROR";
                p.setErrorCode(code != null && code.matches("[A-Za-z0-9_-]{1,100}") ? code : "PROVIDER_ERROR");
                p.setErrorMessage(unknown ? "云端是否受理尚不确定；请核对原任务，勿重新提交复刻"
                    : failure instanceof ServiceException ? failure.getMessage() : "供应商拒绝或任务执行失败，已保留素材和记录");
                p.setErrorMessage(publicErrorMessage(p));
                save(p); job(p, unknown ? "unknown" : "failed", p.getErrorCode());
            });
        } catch (RuntimeException persistenceFailure) {
            log.warn("个人音色任务回执未能保存，需按原任务核对；不自动重发");
        }
    }

    static boolean ambiguous(RuntimeException failure) {
        if (!(failure instanceof AiApiException api)) return true;
        if (Set.of("NO_API_KEY", "BAD_API_KEY").contains(api.getCode())) return false;
        if (api.getHttpStatus() == 429 || "1002".equals(api.getCode())) return false;
        return api.getHttpStatus() == 0 || api.getHttpStatus() >= 500 || api.isRetryable()
            || Set.of("BAD_RESPONSE", "TOO_LARGE").contains(api.getCode());
    }

    public KgfVoiceProfile requireUsable(Long id, String tenant, Long owner) {
        if (!properties.isEnabled()) throw new ServiceException("个人声音复刻功能已停用");
        requireSchema();
        KgfVoiceProfile profile = owned(id, tenant, owner);
        if (!"ready".equals(profile.getStatus())) throw new ServiceException("个人音色尚不可用或已撤回");
        validSource(profile);
        return profile;
    }

    /** 调用方先持有课程锁，再锁音色；撤回音色事务不反向获取课程锁。 */
    KgfVoiceProfile requireUsableLocked(Long id, String tenant, Long owner) {
        if (!properties.isEnabled()) throw new ServiceException("个人声音复刻功能已停用");
        requireSchema();
        KgfVoiceProfile profile = profiles.lockProfile(tenant, owner, id);
        checkOwner(profile, tenant, owner);
        if (!"ready".equals(profile.getStatus())) throw new ServiceException("个人音色尚不可用或已撤回");
        validSource(profile);
        return profile;
    }

    public VoiceProfileVo revoke(Long id) {
        requireSchema();
        String tenant = tenant(); Long owner = actor();
        KgfVoiceProfile task = owned(id, tenant, owner);
        tx.executeWithoutResult(status -> {
            KgfVoiceProfile p = locked(task);
            if (!"revoked".equals(p.getStatus())) disable(p, "本人已撤回个人音色使用");
            else if (!cleaning.contains(id)) {
                if (cleanupInFlight(p)) {
                    p.setCleanupStatus("unsupported"); p.setErrorCode("CLEANUP_UNKNOWN");
                    p.setErrorMessage("云端删除请求缺少完整回执，需人工核对；本平台使用权限仍已停用"); save(p);
                } else if ("failed".equals(p.getCleanupStatus())) {
                    p.setCleanupStatus("pending"); p.setErrorCode("");
                    p.setErrorMessage("已重新排入云端清理，仅处理尚未确认删除的资源"); save(p);
                }
            }
        });
        try { invalidateBindingsIfRevoked(task); }
        finally { scheduleCleanup(id, tenant, owner); }
        return view(owned(id, tenant, owner));
    }

    /** 仅核对原远端 ID；未激活音色查不到，不据此重建、重传或再次复刻。 */
    public VoiceProfileVo reconcile(Long id) {
        requireSchema();
        KgfVoiceProfile p = owned(id, tenant(), actor());
        if (!properties.isEnabled()) return view(p);
        if (expiredLease(p)) {
            tx.executeWithoutResult(status -> {
                KgfVoiceProfile current = locked(p);
                if (expiredLease(current)) {
                    current.setStatus("unknown"); current.setErrorMessage("原任务未取得完整回执，请核对原音色，不能自动重试");
                    save(current); job(current, "unknown", "STALE_ATTEMPT");
                }
            });
        }
        KgfVoiceProfile current = owned(id, p.getTenantId(), p.getOwnerId());
        if ("unknown".equals(current.getStatus()) && Boolean.TRUE.equals(current.getCloneSubmitted())) {
            if (client.isListedClonedVoice(current.getProviderVoiceId())) complete(current);
        }
        return view(owned(id, p.getTenantId(), p.getOwnerId()));
    }

    @EventListener
    public void sourceRetired(KgfMediaAssetService.SourceRetired source) {
        if (!availability.hasSchema()) return;
        try {
            for (KgfVoiceProfile p : profiles.listSource(source.tenantId(), source.ownerId(), source.assetId())) {
                try {
                    tx.executeWithoutResult(status -> disable(locked(p), "源素材已撤回或删除"));
                    try { invalidateBindingsIfRevoked(p); }
                    finally { scheduleCleanup(p.getId(), p.getTenantId(), p.getOwnerId()); }
                } catch (RuntimeException failure) {
                    log.warn("源素材已禁用，单个个人音色的课程解绑或清理记录需核对");
                }
            }
        } catch (RuntimeException failure) {
            // 每次使用仍会重验源授权；事件写入失败不会恢复已撤回素材的权限。
            log.warn("源素材已禁用，个人音色清理记录需核对");
        }
    }

    private void disable(KgfVoiceProfile p, String reason) {
        if ("revoked".equals(p.getStatus())) return;
        boolean uploading = "uploading".equals(p.getStatus());
        boolean fileMayExist = p.getProviderFileId() != null || uploading || "unknown".equals(p.getStatus());
        p.setStatus("revoked"); p.setRevokedAt(new Date()); p.setErrorMessage(reason);
        p.setCleanupStatus(Boolean.TRUE.equals(p.getCloneSubmitted()) || p.getProviderFileId() != null
            || uploading && runningTasks.contains(p.getId()) ? "pending"
            : fileMayExist ? "unsupported" : "not_required");
        if (fileMayExist && p.getProviderFileId() == null) p.setErrorMessage(reason + "；云端原音文件结果不明，需管理员核对清理");
        save(p); job(p, "revoked", "CONSENT_REVOKED"); audit(p, "voice-profile-revoked");
    }

    /** 音色已在先前事务禁用；独立获取课程锁，避免 profile→course 与确认 course→profile 形成死锁。 */
    private void invalidateBindingsIfRevoked(KgfVoiceProfile task) {
        KgfVoiceProfile p = owned(task.getId(), task.getTenantId(), task.getOwnerId());
        if (!"revoked".equals(p.getStatus())) return;
        tx.executeWithoutResult(status -> invalidateBindings(p));
    }

    private void invalidateBindings(KgfVoiceProfile p) {
        List<KgfCourseAssetRef> bindings = refs.selectList(new LambdaQueryWrapper<KgfCourseAssetRef>()
            .eq(KgfCourseAssetRef::getTenantId, p.getTenantId()).eq(KgfCourseAssetRef::getAssetId, p.getAssetId())
            .eq(KgfCourseAssetRef::getAssetVersion, p.getAssetVersion()).eq(KgfCourseAssetRef::getRole, "voice"));
        for (KgfCourseAssetRef ref : bindings) {
            KgfCourse course = courses.selectOne(new LambdaQueryWrapper<KgfCourse>().eq(KgfCourse::getId, ref.getCourseId())
                .eq(KgfCourse::getTenantId, p.getTenantId()).eq(KgfCourse::getCreateBy, p.getOwnerId()).last("FOR UPDATE"));
            if (course == null || !("personal:" + p.getId()).equals(KgfAudioService.voiceProfileId(course))) continue;
            refs.update(null, new LambdaUpdateWrapper<KgfCourseAssetRef>().eq(KgfCourseAssetRef::getId, ref.getId())
                .eq(KgfCourseAssetRef::getTenantId, p.getTenantId()).eq(KgfCourseAssetRef::getAssetId, p.getAssetId())
                .eq(KgfCourseAssetRef::getAssetVersion, p.getAssetVersion()).eq(KgfCourseAssetRef::getRole, "voice")
                .eq(KgfCourseAssetRef::getStatus, "active").set(KgfCourseAssetRef::getStatus, "invalidated")
                .set(KgfCourseAssetRef::getInvalidatedAt, new Date()));
            courses.update(null, new LambdaUpdateWrapper<KgfCourse>().eq(KgfCourse::getId, course.getId())
                .eq(KgfCourse::getTenantId, p.getTenantId())
                .setSql("ext_json = JSON_SET(JSON_REMOVE(COALESCE(ext_json, '{}'), '$.lastVoicePreview'), '$.voicePreviewConfirmed', CAST({0} AS JSON))", "false"));
        }
    }

    private void scheduleCleanup(Long id, String tenant, Long owner) {
        if (!properties.isEnabled()) return;
        try {
            KgfVoiceProfile p = owned(id, tenant, owner);
            if (runningTasks.contains(id) || activeLease(p)) return;
            if (!"revoked".equals(p.getStatus()) || !"pending".equals(p.getCleanupStatus()) || !cleaning.add(id)) return;
            try { runner.submit(() -> TenantHelper.dynamic(tenant, () -> cleanup(p))); }
            catch (RuntimeException failure) { cleaning.remove(id); markCleanupFailure(p, failure, false); }
        } catch (RuntimeException failure) { log.warn("个人音色清理任务尚未排入队列，需核对原记录"); }
    }

    private void cleanup(KgfVoiceProfile p) {
        try {
            KgfVoiceProfile current = owned(p.getId(), p.getTenantId(), p.getOwnerId());
            if (!"revoked".equals(current.getStatus()) || !"pending".equals(current.getCleanupStatus()) || activeLease(current)) return;
            if (Boolean.TRUE.equals(current.getCloneSubmitted()) && current.getProviderVoiceDeletedAt() == null) {
                deleteResource(current, false);
            }
            current = owned(p.getId(), p.getTenantId(), p.getOwnerId());
            if (current.getProviderFileId() != null && current.getProviderFileDeletedAt() == null) {
                deleteResource(current, true);
            }
            tx.executeWithoutResult(status -> {
                KgfVoiceProfile latest = locked(p);
                if (!"revoked".equals(latest.getStatus())) return;
                boolean complete = latest.getProviderFileId() != null && latest.getProviderFileDeletedAt() != null
                    && (!Boolean.TRUE.equals(latest.getCloneSubmitted()) || latest.getProviderVoiceDeletedAt() != null);
                if (complete) {
                    latest.setCleanupStatus("completed"); latest.setErrorCode("");
                    latest.setErrorMessage("本平台已停用，并已确认删除全部已知云端资源");
                } else if (!Set.of("failed", "unsupported").contains(latest.getCleanupStatus())) {
                    latest.setCleanupStatus("unsupported"); latest.setErrorCode("CLEANUP_UNKNOWN");
                }
                if ("unsupported".equals(latest.getCleanupStatus())) {
                    latest.setErrorMessage("云端资源编号或删除回执不完整，需人工核对；本平台使用权限仍已停用");
                } else if ("failed".equals(latest.getCleanupStatus())) {
                    latest.setErrorMessage("本平台已停用，云端清理未完成；可显式重试尚未确认删除的资源");
                }
                save(latest);
            });
        } catch (RuntimeException failure) {
            log.warn("个人音色云端清理回执未能完整保存，保留原资源编号及请求标记供人工核对");
        }
        finally { cleaning.remove(p.getId()); }
    }

    private void deleteResource(KgfVoiceProfile p, boolean file) {
        if (!beginCleanup(p, file)) return;
        try {
            if (file) client.deleteCloneFile(p.getProviderFileId()); else client.deleteClonedVoice(p.getProviderVoiceId());
            recordDeleted(p, file);
        } catch (RuntimeException failure) { markCleanupFailure(p, failure, true); }
    }

    private static boolean activeLease(KgfVoiceProfile p) {
        return p.getLeaseExpiresAt() != null && p.getLeaseExpiresAt().after(new Date());
    }

    /** 请求发出前持久标记，进程中断后不能把无回执的删除当作安全重试。 */
    private boolean beginCleanup(KgfVoiceProfile task, boolean file) {
        boolean[] proceed = {false};
        tx.executeWithoutResult(status -> {
            KgfVoiceProfile p = locked(task);
            if (!"revoked".equals(p.getStatus()) || activeLease(p) || cleanupInFlight(p)) return;
            if (file ? p.getProviderFileDeletedAt() != null : p.getProviderVoiceDeletedAt() != null) return;
            p.setErrorCode(file ? "CLEANUP_FILE_IN_FLIGHT" : "CLEANUP_VOICE_IN_FLIGHT");
            p.setErrorMessage("本平台已停用，正在等待云端清理回执"); save(p); proceed[0] = true;
        });
        return proceed[0];
    }

    private static boolean cleanupInFlight(KgfVoiceProfile p) {
        return "CLEANUP_VOICE_IN_FLIGHT".equals(p.getErrorCode()) || "CLEANUP_FILE_IN_FLIGHT".equals(p.getErrorCode());
    }

    private void recordDeleted(KgfVoiceProfile task, boolean file) {
        tx.executeWithoutResult(status -> {
            KgfVoiceProfile p = locked(task);
            if (!"revoked".equals(p.getStatus())) throw new ServiceException("云端清理回执对应的本地状态已变化");
            if (file) p.setProviderFileDeletedAt(new Date()); else p.setProviderVoiceDeletedAt(new Date());
            p.setErrorCode("unsupported".equals(p.getCleanupStatus()) ? "CLEANUP_UNKNOWN"
                : "failed".equals(p.getCleanupStatus()) ? "CLEANUP_REJECTED" : ""); save(p);
        });
    }

    private void markCleanupFailure(KgfVoiceProfile task, RuntimeException failure, boolean attempted) {
        tx.executeWithoutResult(status -> {
            KgfVoiceProfile p = locked(task);
            if (!"revoked".equals(p.getStatus())) return;
            boolean unknown = "unsupported".equals(p.getCleanupStatus()) || attempted && ambiguous(failure);
            p.setCleanupStatus(unknown ? "unsupported" : "failed");
            p.setErrorCode(unknown ? "CLEANUP_UNKNOWN" : "CLEANUP_REJECTED");
            p.setErrorMessage(unknown ? "云端删除结果不明，需人工核对，不能以查不到音色推断删除成功"
                : "本平台已停用，云端清理未完成；可显式重试尚未确认删除的资源");
            save(p);
        });
    }

    private KgfMediaAsset validSource(KgfVoiceProfile p) {
        KgfMediaAsset source = assets.requireReadyForOwner(p.getAssetId(), p.getTenantId(), p.getOwnerId());
        requireAudioSource(source);
        if (!Objects.equals(p.getAssetVersion(), source.getVersion()) || !Objects.equals(p.getConsentId(), source.getConsentId())) {
            throw new ServiceException("声音源素材版本或授权已变化，请重新审核");
        }
        return source;
    }

    private static void requireAudioSource(KgfMediaAsset source) {
        if (source == null || source.getContentType() == null
            || !(source.getContentType().startsWith("audio/") && "voice".equals(source.getKind())
            || source.getContentType().startsWith("video/") && "avatar".equals(source.getKind()))) {
            throw new ServiceException("请选择本人已授权的音频或带人声的视频");
        }
    }

    private VoiceProfileVo view(KgfVoiceProfile p) {
        boolean canUse = false;
        String reason = publicErrorMessage(p);
        if ("ready".equals(p.getStatus())) {
            try { requireUsable(p.getId(), p.getTenantId(), p.getOwnerId()); canUse = true; }
            catch (ServiceException unavailable) { reason = unavailable.getMessage(); }
        }
        if (expiredLease(p)) {
            var view = VoiceProfileVo.from(p, false, "原任务回执未完成，请核对原任务，勿重新提交");
            return new VoiceProfileVo(view.id(), view.assetId(), view.assetVersion(), view.label(), view.provider(),
                "unknown", false, false, view.errorMessage(), view.cleanupStatus(), view.createdAt());
        }
        boolean canRetry = false;
        if (isRetryableFailure(p) && !activeLease(p) && !runningTasks.contains(p.getId())) {
            try { requireRetryEvidence(p, isLocalBusyFailure(p)); canRetry = true; } catch (RuntimeException unavailable) { /* 不放开失效的原授权。 */ }
        }
        return VoiceProfileVo.from(p, canUse, canRetry, reason);
    }

    /** 对历史失败记录只派生展示说明，不改写状态或触发供应商请求。 */
    private static String publicErrorMessage(KgfVoiceProfile p) {
        if (isRealNameFailure(p)) return MINIMAX_REAL_NAME_REQUIRED;
        if (isLocalBusyFailure(p)) return LOCAL_MEDIA_BUSY_MESSAGE;
        if ("minimax".equals(p.getProvider()) && "failed".equals(p.getStatus()) && "2061".equals(p.getErrorCode())) {
            return MINIMAX_PLAN_NOT_SUPPORTED;
        }
        return p.getErrorMessage();
    }

    private static boolean isRealNameFailure(KgfVoiceProfile p) {
        return "minimax".equals(p.getProvider()) && "failed".equals(p.getStatus()) && "2038".equals(p.getErrorCode());
    }

    private static boolean isLocalBusyFailure(KgfVoiceProfile p) {
        return "minimax".equals(p.getProvider()) && "failed".equals(p.getStatus()) && LOCAL_MEDIA_BUSY.equals(p.getErrorCode());
    }

    private static boolean isRetryableFailure(KgfVoiceProfile p) {
        return isRealNameFailure(p) || isLocalBusyFailure(p);
    }

    /** 调用方持有档案行锁；晚到的旧 worker 不得改写新尝试的状态或租约。 */
    private boolean matchesAttempt(KgfVoiceProfile p, int attempt) {
        KgfMediaJob job = p.getJobId() == null ? null : jobs.selectById(p.getJobId());
        return job != null && Objects.equals(job.getTenantId(), p.getTenantId())
            && Objects.equals(job.getAssetId(), p.getAssetId()) && Objects.equals(job.getAssetVersion(), p.getAssetVersion())
            && "minimax".equals(job.getProvider()) && "voice_clone".equals(job.getStage())
            && (job.getRetryCount() == null ? 0 : job.getRetryCount()) == attempt;
    }

    private static boolean expiredLease(KgfVoiceProfile p) {
        return RUNNING.contains(p.getStatus()) && p.getLeaseExpiresAt() != null && p.getLeaseExpiresAt().before(new Date());
    }

    private KgfVoiceProfile owned(Long id, String tenant, Long owner) {
        if (id == null || id <= 0) throw new ServiceException("个人音色编号无效");
        KgfVoiceProfile p = profiles.selectById(id);
        checkOwner(p, tenant, owner);
        return p;
    }

    private KgfVoiceProfile locked(KgfVoiceProfile task) {
        KgfVoiceProfile p = profiles.lockProfile(task.getTenantId(), task.getOwnerId(), task.getId());
        checkOwner(p, task.getTenantId(), task.getOwnerId());
        return p;
    }

    private static void checkOwner(KgfVoiceProfile p, String tenant, Long owner) {
        if (p == null || owner == null || !owner.equals(p.getOwnerId()) || !Objects.equals(tenant, p.getTenantId())) {
            throw new ServiceException("个人音色不存在或无权访问");
        }
    }

    private void save(KgfVoiceProfile p) {
        p.setUpdateTime(new Date());
        if (profiles.updateById(p) != 1) throw new ServiceException("声音任务状态保存失败，请核对原任务");
    }

    private void job(KgfVoiceProfile p, String status, String error) {
        if (p.getJobId() == null) return;
        KgfMediaJob job = new KgfMediaJob(); job.setId(p.getJobId()); job.setTenantId(p.getTenantId());
        job.setStatus(status); job.setErrorCode(error == null ? "" : error); job.setUpdateTime(new Date());
        if ("processing".equals(status)) job.setStartedAt(new Date()); else job.setFinishedAt(new Date());
        if (jobs.updateById(job) != 1) throw new ServiceException("声音任务回执保存失败");
    }

    private void audit(KgfVoiceProfile p, String action) {
        audit(p, action, action + "-" + p.getId());
    }

    private void audit(KgfVoiceProfile p, String action, String key) {
        KgfMediaAudit audit = new KgfMediaAudit(); audit.setTenantId(p.getTenantId()); audit.setAssetId(p.getAssetId());
        audit.setActorId(p.getOwnerId()); audit.setAction(action); audit.setToStatus(p.getStatus());
        audit.setIdempotencyKey(key); audit.setDetailsJson("{\"voiceProfileId\":\"" + p.getId() + "\"}");
        audits.insert(audit);
    }

    private void requireSchema() {
        if (!availability.hasSchema()) throw new ServiceException("个人音色数据表尚未迁移或数据库暂不可用");
    }

    private static void validateRequest(VoiceProfileBo request) {
        if (request == null || request.getAssetId() == null || request.getAssetId() <= 0
            || request.getAssetVersion() == null || request.getAssetVersion() <= 0
            || request.getLabel() == null || request.getLabel().isBlank() || request.getLabel().trim().length() > 100) {
            throw new ServiceException("请选择声音素材并填写 1–100 字名称");
        }
        if (!Boolean.TRUE.equals(request.getExternalConsentAccepted()) || !CONSENT_POLICY_VERSION.equals(request.getConsentPolicyVersion())) {
            throw new ServiceException("请阅读并明确同意当前 MiniMax 声音复刻及外传说明");
        }
        try {
            if (!UUID.fromString(request.getRequestId()).toString().equals(request.getRequestId())) throw new IllegalArgumentException();
        } catch (RuntimeException failure) { throw new ServiceException("声音任务请求编号无效，请刷新后重试"); }
    }

    private static void requireSameRequest(KgfVoiceProfile previous, VoiceProfileBo request) {
        if (!Objects.equals(previous.getAssetId(), request.getAssetId())
            || !Objects.equals(previous.getAssetVersion(), request.getAssetVersion())
            || !previous.getLabel().equals(request.getLabel().trim())) {
            throw new ServiceException("请求编号已用于不同内容或素材版本，请刷新页面");
        }
    }

    static Long actor() {
        Long owner = LoginHelper.getUserId();
        if (owner == null || owner <= 0) throw new ServiceException("缺少登录用户上下文");
        return owner;
    }

    static String tenant() {
        String tenant = TenantHelper.getTenantId();
        if (tenant == null || tenant.isBlank()) {
            if (TenantHelper.isEnable()) throw new ServiceException("缺少租户上下文");
            return "000000";
        }
        return tenant;
    }
}
