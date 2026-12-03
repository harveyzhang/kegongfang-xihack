package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.ai.domain.KgfAiRun;
import org.dromara.kgf.ai.mapper.KgfAiRunMapper;
import org.dromara.kgf.ai.minimax.*;
import org.dromara.kgf.ai.minimax.video.VideoRequest;
import org.dromara.kgf.ai.minimax.video.VideoTask;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfMedia;
import org.dromara.kgf.biz.domain.vo.PromotionVo;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfMediaMapper;
import org.dromara.kgf.biz.support.CourseJson;
import org.dromara.kgf.biz.support.LedgerCrypto;
import org.dromara.kgf.biz.support.Texts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * 海螺宣传片：共享账号及各租户每日最多 5 次持久化创建预留；跨实例部署需改成分布式额度锁。
 * 供应商调用和本地合成均在数据库事务外；创建结果不明不重发，查询/下载/合成只续作原 taskId。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KgfPromotionService {
    private static final String FIELD = "promotion";
    private static final String KIND = "promotion";
    private static final ZoneId QUOTA_ZONE = ZoneId.of("Asia/Shanghai");
    private static final long MAX_VIDEO_BYTES = 100L * 1024 * 1024;
    private static final long MAX_AUDIO_BYTES = 25L * 1024 * 1024;
    private final Object[] tenantLocks = Stream.generate(Object::new).limit(64).toArray();
    private final Object quotaLock = new Object();
    private final Set<String> submitting = ConcurrentHashMap.newKeySet();
    @Value("${kgf.promotion.enabled:false}")
    private boolean enabled;
    private final KgfCourseMapper courseMapper;
    private final KgfMediaMapper mediaMapper;
    private final KgfAiRunMapper runMapper;
    private final VideoClient video;
    private final MiniMaxProperties props;
    private final KgfPublicService publicService;
    private final KgfMediaAssetService mediaAssets;
    private final KgfMediaObjectStore store;
    private final KgfPromotionComposer composer;
    private final TransactionTemplate tx;

    /** 只读数据库状态，不向供应商查询。 */
    public PromotionVo get(Long courseId) {
        return view(courseId, state(requireOwned(courseId, false)));
    }

    public PromotionVo create(Long courseId, boolean costConfirmed, boolean newAttempt) {
        KgfCourse owned = requireOwned(courseId, false);
        requireEnabled();
        if (!costConfirmed) throw new ServiceException("请先明确确认本次宣传片生成可能产生供应商费用");
        synchronized (lock(owned.getTenantId())) {
            KgfCourse course = requireOwned(courseId, false);
            requirePublished(course);
            ObjectNode previous = state(course);
            if (!previous.isEmpty() && !(List.of("failed", "stale", "complete").contains(previous.path("status").asText()) && newAttempt)) {
                return view(courseId, previous);
            }
            requireProviderConfigured();
            KgfMedia track = selectTrack(course);
            byte[] audio = readAudio(track);
            String prompt = "制作 10 秒 768P 课程宣传视觉，无真人素材、无人物肖像、无配音。使用抽象图形与简洁教学场景。"
                + "课程标题：" + Texts.truncate(course.getTitle(), 200) + "。课程简介：" + Texts.truncate(course.getSummary(), 500)
                + "。不添加资料中没有的功效或承诺。";
            ObjectNode current = CourseJson.mapper().createObjectNode();
            current.put("attemptId", UUID.randomUUID().toString());
            current.put("status", "submitting");
            current.put("createdAt", Instant.now().toString());
            current.put("courseVersion", version(course));
            writeCleanupSources(current, sourceKeysToRetire(previous));
            long previousMediaId = previous.path("mediaId").asLong(previous.path("previousMediaId").asLong(0));
            if (previousMediaId > 0) current.put("previousMediaId", String.valueOf(previousMediaId));
            current.put("trackMediaId", track.getId().toString());
            current.put("trackIdentity", identity(track));
            current.put("trackSha256", LedgerCrypto.sha256Hex(audio));
            current.put("volume", KgfMedia.BGM.equals(track.getKind())
                ? KgfBackgroundMusicService.snapshot(course).path("volume").asDouble(0.2) : 1.0);
            // 额度行和 submitting 在同一短事务先提交；日志落库失败绝不继续发起付费请求。
            synchronized (quotaLock) {
                tx.executeWithoutResult(status -> {
                    KgfCourse fresh = requireOwned(courseId, true);
                    requirePublished(fresh);
                    checkTrack(fresh, current);
                    LocalDate day = LocalDate.now(QUOTA_ZONE);
                    // 所有租户共享同一视频账号；这里只跨租户读取计数，绝不读取或返回其它租户明细。
                    long accountUsed = TenantHelper.ignore(() -> runMapper.selectCount(dailyReservations(day)));
                    if (accountUsed >= 5) throw new ServiceException("平台共享视频账号今日已达到 5 次宣传片创建上限");
                    long used = runMapper.selectCount(dailyReservations(day).eq(KgfAiRun::getTenantId, fresh.getTenantId()));
                    if (used >= 5) throw new ServiceException("本租户今日已达到 5 次宣传片创建上限");
                    KgfAiRun reservation = new KgfAiRun();
                    reservation.setTenantId(fresh.getTenantId()); reservation.setCreateBy(fresh.getCreateBy());
                    reservation.setCreateTime(new Date()); reservation.setScene("promotion.create");
                    reservation.setModel(props.getVideoModel()); reservation.setInputChars(prompt.length());
                    reservation.setLatencyMs(0L); reservation.setStatus("RESERVED");
                    reservation.setOutputRef("attempt=" + current.path("attemptId").asText());
                    if (runMapper.insert(reservation) != 1) throw new ServiceException("无法持久化宣传片额度预留，未提交供应商");
                    current.put("reservationId", String.valueOf(reservation.getId()));
                    patch(fresh, current, previous.path("attemptId").asText(""));
                });
            }
            cleanupSources(course, current);
            String attemptId = current.path("attemptId").asText();
            submitting.add(attemptId);
            try {
                // submit 是真实调用证据；create 是额度预留，二者分开避免日志失败或重复计数破坏限额。
                String taskId = video.create(AiCallMeta.scene("promotion.submit"), VideoRequest.text(prompt, 10));
                if (taskId == null || !taskId.matches("[A-Za-z0-9_-]{1,160}")) throw new ServiceException("供应商未返回有效任务编号");
                current.put("taskId", taskId);
                current.put("status", "queued");
                save(courseId, current);
            } catch (RuntimeException failure) {
                boolean knownTask = !current.path("taskId").asText("").isBlank();
                current.put("status", knownTask ? "queued" : "unknown");
                current.put("errorMessage", knownTask
                    ? "任务编号已返回，本地状态保存未完成，请保留编号并刷新原任务；不会重新提交生成"
                    : "提交结果未能确认，请保留任务编号并人工核对；不会自动重新创建收费任务");
                saveSafely(courseId, current);
            } finally {
                submitting.remove(attemptId);
            }
            return view(courseId, current);
        }
    }

    public PromotionVo refresh(Long courseId) {
        KgfCourse owned = requireOwned(courseId, false);
        requireEnabled();
        synchronized (lock(owned.getTenantId())) {
            KgfCourse course = requireOwned(courseId, false);
            ObjectNode current = state(course);
            if ("complete".equals(current.path("status").asText())) {
                cleanupSources(course, current);
                return view(courseId, current);
            }
            if (current.isEmpty() || List.of("failed", "stale").contains(current.path("status").asText())) return view(courseId, current);
            String taskId = current.path("taskId").asText("");
            if (taskId.isBlank()) return view(courseId, current);
            String outputKey = null;
            List<String> retired = new ArrayList<>();
            try {
                requirePublished(course);
                KgfMedia track = checkTrack(course, current);
                byte[] audio = readAudio(track);
                if (!LedgerCrypto.sha256Hex(audio).equals(current.path("trackSha256").asText())) {
                    throw stale("课程音轨内容已变化");
                }
                byte[] source = cachedSource(current);
                if (source == null) {
                    VideoTask task = video.query(taskId);
                    if (!taskId.equals(task.taskId())) throw new ServiceException("供应商任务编号不匹配");
                    if ("failed".equals(task.status())) {
                        current.put("status", "failed"); current.put("errorMessage", "供应商生成失败；只有重新确认费用后才可显式新建");
                        save(courseId, current); return view(courseId, current);
                    }
                    if (!task.succeeded()) {
                        current.put("status", "running".equals(task.status()) ? "running" : "queued");
                        current.remove("errorMessage"); save(courseId, current); return view(courseId, current);
                    }
                    source = video.download(task);
                    if (source == null || source.length == 0 || source.length > MAX_VIDEO_BYTES) throw new ServiceException("宣传视频大小无效");
                    String sourceKey = objectPrefix(course, current) + "/source.mp4";
                    store.put(sourceKey, source, "video/mp4");
                    current.put("sourceKey", sourceKey);
                }
                current.put("status", "composing"); current.remove("errorMessage"); save(courseId, current);
                byte[] completed = composer.compose(source, audio, track.getContentType(), current.path("volume").asDouble(1));
                outputKey = objectPrefix(course, current) + "/complete.mp4";
                store.put(outputKey, completed, "video/mp4");
                final String readyKey = outputKey;
                ObjectNode[] committed = new ObjectNode[1];
                tx.executeWithoutResult(status -> {
                    KgfCourse fresh = requireOwned(courseId, true);
                    requirePublished(fresh);
                    mediaAssets.requireReadyForCourseLocked(courseId);
                    checkTrack(fresh, current);
                    ensureAttempt(fresh, current);
                    KgfMedia row = new KgfMedia(); row.setTenantId(fresh.getTenantId()); row.setCreateBy(fresh.getCreateBy());
                    row.setCourseId(courseId); row.setKind(KIND); row.setObjectKey(readyKey); row.setContentType("video/mp4");
                    row.setDurationMs(10000);
                    ObjectNode meta = CourseJson.mapper().createObjectNode();
                    meta.put("attemptId", current.path("attemptId").asText()); meta.put("sha256", LedgerCrypto.sha256Hex(completed));
                    meta.put("resolution", "768P"); meta.put("durationSeconds", 10); row.setMetaJson(meta.toString());
                    if (mediaMapper.insert(row) != 1 || row.getId() == null) throw new ServiceException("宣传成片保存失败");
                    ObjectNode finalState = current.deepCopy(); finalState.put("status", "complete");
                    finalState.put("mediaId", row.getId().toString()); finalState.remove("errorMessage");
                    writeCleanupSources(finalState, sourceKeysToRetire(current));
                    finalState.remove("sourceKey");
                    long priorId = current.path("previousMediaId").asLong(0);
                    KgfMedia prior = priorId <= 0 ? null : mediaMapper.selectById(priorId);
                    if (belongsToCourse(prior, fresh) && KIND.equals(prior.getKind()) && !prior.getId().equals(row.getId())) {
                        mediaMapper.deleteById(prior.getId());
                        retired.add(prior.getObjectKey());
                    }
                    finalState.remove("previousMediaId");
                    patch(fresh, finalState, current.path("attemptId").asText());
                    committed[0] = finalState;
                });
                // 事务提交成功后才向调用方宣称完成；提交失败不能把不存在的 mediaId 回写为 complete。
                current.removeAll(); current.setAll(committed[0]);
                cleanupSources(course, current);
                retired.forEach(key -> cleanup(key, courseId));
            } catch (RuntimeException failure) {
                if (outputKey != null) cleanup(outputKey, courseId);
                // taskId 已知，失败仅影响续作，不重建；缓存可用则下次不再下载。
                if (failure instanceof ServiceException business && Objects.equals(business.getCode(), 409)) {
                    current.put("status", "stale");
                    current.put("errorMessage", "课程版本或音轨已变化，本次任务已失效；需要重新确认费用并显式新建");
                } else {
                    current.put("errorMessage", "原任务续作未完成，请确认课程仍已发布、音轨与授权有效后刷新重试；不会重新提交生成");
                }
                saveSafely(courseId, current);
            }
            return view(courseId, current);
        }
    }

    public KgfPublicService.MediaPayload content(Long courseId) {
        KgfCourse course = requireOwned(courseId, false);
        requirePublished(course);
        ObjectNode current = state(course);
        if (!"complete".equals(current.path("status").asText())) throw new ServiceException("宣传片尚未完成");
        checkTrack(course, current);
        KgfMedia row = mediaMapper.selectById(current.path("mediaId").asLong());
        if (!belongsToCourse(row, course) || !KIND.equals(row.getKind())) throw new ServiceException("宣传片不存在");
        JsonNode meta = CourseJson.readOrNull(row.getMetaJson());
        if (meta == null || !current.path("attemptId").asText().equals(meta.path("attemptId").asText())) throw new ServiceException("宣传片版本不一致");
        return new KgfPublicService.MediaPayload(store.get(row.getObjectKey()), "video/mp4");
    }

    private KgfMedia selectTrack(KgfCourse course) {
        for (KgfMedia row : mediaMapper.selectList(new LambdaQueryWrapper<KgfMedia>()
            .eq(KgfMedia::getTenantId, course.getTenantId()).eq(KgfMedia::getCourseId, course.getId())
            .in(KgfMedia::getKind, KgfMedia.AUDIO, KgfMedia.BGM).orderByAsc(KgfMedia::getId))) {
            if (validTrack(row, course)) return row;
        }
        throw new ServiceException("课程需要已有讲解音频或已确认使用权的背景音乐，不能生成无音轨宣传片");
    }

    private KgfMedia checkTrack(KgfCourse course, ObjectNode current) {
        KgfMedia row = mediaMapper.selectById(current.path("trackMediaId").asLong());
        if (version(course) != current.path("courseVersion").asInt(-1) || !validTrack(row, course)
            || !identity(row).equals(current.path("trackIdentity").asText())) throw stale("课程版本或音轨已变化");
        JsonNode meta = CourseJson.readOrNull(row.getMetaJson());
        String expected = meta == null ? "" : meta.path("sha256").asText("");
        if (!expected.isBlank() && !expected.equals(current.path("trackSha256").asText())) throw stale("课程音轨摘要已变化");
        return row;
    }

    private static boolean validTrack(KgfMedia row, KgfCourse course) {
        return belongsToCourse(row, course) && row.getContentType() != null && row.getContentType().startsWith("audio/")
            && row.getObjectKey() != null && !row.getObjectKey().isBlank()
            && (KgfMedia.AUDIO.equals(row.getKind()) || KgfBackgroundMusicService.isCurrentMusic(course, row));
    }

    private static boolean belongsToCourse(KgfMedia row, KgfCourse course) {
        return row != null && Objects.equals(course.getId(), row.getCourseId())
            && Objects.equals(course.getTenantId(), row.getTenantId());
    }

    private byte[] readAudio(KgfMedia row) {
        byte[] bytes = store.get(row.getObjectKey());
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_AUDIO_BYTES) throw new ServiceException("课程音轨为空或超过 25 MB");
        return bytes;
    }

    private byte[] cachedSource(ObjectNode current) {
        String key = current.path("sourceKey").asText("");
        if (key.isBlank()) return null;
        try {
            byte[] bytes = store.get(key);
            return bytes != null && bytes.length > 0 && bytes.length <= MAX_VIDEO_BYTES ? bytes : null;
        } catch (RuntimeException ignored) { return null; }
    }

    private void save(Long courseId, ObjectNode current) {
        tx.executeWithoutResult(status -> {
            KgfCourse fresh = requireOwned(courseId, true); ensureAttempt(fresh, current);
            patch(fresh, current, current.path("attemptId").asText());
        });
    }

    private void saveSafely(Long courseId, ObjectNode current) {
        try { save(courseId, current); }
        catch (RuntimeException ignored) { log.warn("课程 {} 宣传任务状态保存失败，保留已有记录等待人工核对", courseId); }
    }

    private void patch(KgfCourse course, ObjectNode value, String expectedAttempt) {
        LambdaUpdateWrapper<KgfCourse> update = new LambdaUpdateWrapper<KgfCourse>()
            .eq(KgfCourse::getId, course.getId()).eq(KgfCourse::getTenantId, course.getTenantId())
            .eq(KgfCourse::getCreateBy, course.getCreateBy())
            .setSql("ext_json = JSON_SET(COALESCE(ext_json, '{}'), '$.promotion', CAST({0} AS JSON))", value.toString())
            .set(KgfCourse::getUpdateTime, new Date());
        if (!expectedAttempt.isBlank()) update.apply("JSON_UNQUOTE(JSON_EXTRACT(ext_json, '$.promotion.attemptId')) = {0}", expectedAttempt);
        if (courseMapper.update(null, update) != 1) throw new ServiceException("宣传任务状态已变化，请刷新后重试");
    }

    private static void ensureAttempt(KgfCourse course, ObjectNode current) {
        if (!state(course).path("attemptId").asText().equals(current.path("attemptId").asText())) throw new ServiceException("宣传任务已变化");
    }

    private static ObjectNode state(KgfCourse course) {
        JsonNode ext = CourseJson.readOrNull(course.getExtJson());
        JsonNode value = ext == null ? null : ext.path(FIELD);
        return value != null && value.isObject() ? (ObjectNode) value.deepCopy() : CourseJson.mapper().createObjectNode();
    }

    private PromotionVo view(Long courseId, ObjectNode current) {
        String status = current.path("status").asText("none");
        Long mediaId = current.has("mediaId") ? current.path("mediaId").asLong() : null;
        String error = enabled ? current.path("errorMessage").asText("") : "宣传片功能尚未启用，不会调用供应商";
        // 进程中断留下的 submitting 没有可靠任务回执；只读接口说明不确定性，不自动再提交。
        if ("submitting".equals(status) && !submitting.contains(current.path("attemptId").asText())) {
            status = "unknown";
            if (enabled) error = "上次提交结果未确认，请人工核对供应商任务；不会自动重新创建";
        }
        return new PromotionVo(enabled, status, current.path("attemptId").asText(""), current.path("taskId").asText(""),
            current.path("createdAt").asText(""), error, mediaId,
            "complete".equals(status) && mediaId != null ? "/kgf/course/" + courseId + "/promotion/content" : null,
            10, "768P", AiCost.video(props.getPricing(), 10));
    }

    private void requirePublished(KgfCourse course) {
        if (!KgfCourse.PUBLISHED.equals(course.getStatus())) throw new ServiceException("只有已发布且授权有效的课程可生成或查看宣传片");
        publicService.course(course.getId(), "zh");
    }

    private KgfCourse requireOwned(Long id, boolean lock) {
        Long actor = LoginHelper.getUserId(); String tenant = TenantHelper.getTenantId();
        if (actor == null || actor <= 0 || (TenantHelper.isEnable() && (tenant == null || tenant.isBlank()))) throw new ServiceException("缺少登录用户或租户上下文");
        if (tenant == null || tenant.isBlank()) tenant = "000000";
        if (id == null || id <= 0) throw new ServiceException("课程 ID 无效");
        KgfCourse course = lock ? courseMapper.selectOne(new LambdaQueryWrapper<KgfCourse>().eq(KgfCourse::getId, id).last("FOR UPDATE")) : courseMapper.selectById(id);
        if (course == null || !actor.equals(course.getCreateBy()) || !tenant.equals(course.getTenantId())) throw new ServiceException("课程不存在或无权操作宣传片");
        return course;
    }

    private static LambdaQueryWrapper<KgfAiRun> dailyReservations(LocalDate day) {
        return new LambdaQueryWrapper<KgfAiRun>().eq(KgfAiRun::getScene, "promotion.create")
            .ge(KgfAiRun::getCreateTime, Date.from(day.atStartOfDay(QUOTA_ZONE).toInstant()))
            .lt(KgfAiRun::getCreateTime, Date.from(day.plusDays(1).atStartOfDay(QUOTA_ZONE).toInstant()));
    }

    private void requireProviderConfigured() {
        String key = props.keyFor(Capability.VIDEO);
        if (key == null || key.isBlank() || !key.strip().chars().allMatch(c -> c >= 0x21 && c <= 0x7e)) throw new ServiceException("海螺视频供应商尚未正确配置");
        if (!"768P".equalsIgnoreCase(props.getVideoResolution())) throw new ServiceException("宣传片要求供应商输出 768P，请核对视频配置");
    }

    private void requireEnabled() { if (!enabled) throw new ServiceException("宣传片功能尚未启用，不会调用供应商"); }
    private static ServiceException stale(String message) { return new ServiceException(message, 409); }
    private Object lock(String tenant) { return tenantLocks[Math.floorMod(tenant.hashCode(), tenantLocks.length)]; }
    private static int version(KgfCourse course) { return course.getVersion() == null ? 0 : course.getVersion(); }
    private static String identity(KgfMedia row) { return LedgerCrypto.sha256Hex(row.getId() + "|" + row.getKind() + "|" + row.getContentType() + "|" + row.getObjectKey()); }
    private static String objectPrefix(KgfCourse course, ObjectNode state) { return "kgf/promotion/" + course.getTenantId() + "/" + course.getId() + "/" + state.path("attemptId").asText(); }

    /** 旧尝试的源缓存及尚未清理成功的指针必须先随新状态落库，再尝试删除。 */
    private static Set<String> sourceKeysToRetire(ObjectNode state) {
        Set<String> keys = new LinkedHashSet<>();
        for (String field : List.of("cleanupSourceKeys", "previousSourceKeys")) {
            for (JsonNode value : state.path(field)) if (value.isTextual() && !value.asText().isBlank()) keys.add(value.asText());
        }
        String activeSource = state.path("sourceKey").asText("");
        if (!activeSource.isBlank()) keys.add(activeSource);
        return keys;
    }

    private static void writeCleanupSources(ObjectNode state, Set<String> keys) {
        state.remove("previousSourceKeys");
        if (keys.isEmpty()) state.remove("cleanupSourceKeys");
        else {
            var pending = state.putArray("cleanupSourceKeys");
            keys.forEach(pending::add);
        }
    }

    /** 只在新建/完成/显式刷新完成任务时调用；GET 不执行清理。失败指针继续保留。 */
    private void cleanupSources(KgfCourse course, ObjectNode current) {
        Set<String> remaining = new LinkedHashSet<>();
        boolean changed = false;
        String prefix = "kgf/promotion/" + course.getTenantId() + "/" + course.getId() + "/";
        for (JsonNode value : current.path("cleanupSourceKeys")) {
            String key = value.asText();
            if (!key.startsWith(prefix) || !key.endsWith("/source.mp4")) {
                remaining.add(key);
                continue;
            }
            try {
                store.delete(key);
                changed = true;
            } catch (RuntimeException failure) {
                remaining.add(key);
                log.warn("课程 {} 宣传片源缓存清理失败，保留待清理指针", course.getId());
            }
        }
        if (changed) {
            writeCleanupSources(current, remaining);
            // 保存失败时旧数据库记录仍保留指针，下次幂等删除即可，不会丢失恢复入口。
            saveSafely(course.getId(), current);
        }
    }

    private void cleanup(String key, Long courseId) {
        try { store.delete(key); } catch (RuntimeException ignored) { log.warn("课程 {} 宣传片临时对象清理失败，需人工核对", courseId); }
    }
}
