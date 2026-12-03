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
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfMedia;
import org.dromara.kgf.biz.domain.vo.BackgroundMusicVo;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfMediaMapper;
import org.dromara.kgf.biz.support.CourseJson;
import org.dromara.kgf.biz.support.LedgerCrypto;
import org.dromara.kgf.biz.support.Texts;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** 背景音乐导入；仅记录本人权利自声明，不执行版权核验或供应商生成。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KgfBackgroundMusicService {
    static final String EXT_FIELD = "backgroundMusic";
    private static final long MAX_BYTES = 25L * 1024 * 1024;
    private static final List<String> EDITABLE = List.of(KgfCourse.REVIEW, KgfCourse.FAILED, KgfCourse.OFFLINE);
    private final KgfCourseMapper courseMapper;
    private final KgfMediaMapper mediaMapper;
    private final KgfMediaObjectStore store;
    private final KgfMediaInspector inspector;
    private final TransactionTemplate tx;

    public BackgroundMusicVo upload(Long courseId, MultipartFile file, boolean rightsConfirmed, String scope, double volume) {
        KgfCourse course = requireOwned(courseId, false);
        requireEditable(course);
        String useScope = scope == null ? "" : scope.trim();
        if (!rightsConfirmed || useScope.isEmpty() || useScope.length() > 500) {
            throw new ServiceException("请明确确认有权将音乐用于本课程，并填写不超过 500 字的使用范围");
        }
        if (!Double.isFinite(volume) || volume < 0 || volume > 1) throw new ServiceException("背景音量必须在 0 至 1 之间");
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES) throw new ServiceException("请选择不超过 25 MB 的背景音乐");
        byte[] bytes;
        try { bytes = file.getBytes(); }
        catch (IOException e) { throw new ServiceException("读取背景音乐失败"); }
        if (bytes.length == 0 || bytes.length > MAX_BYTES) throw new ServiceException("背景音乐大小不符合要求");
        String contentType = file.getContentType() == null ? "" : file.getContentType().split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        var inspection = inspector.inspect("voice", contentType, bytes);
        if (inspection.durationSeconds() == null || inspection.durationSeconds() <= 0 || inspection.durationSeconds() > 600) {
            throw new ServiceException("背景音乐真实时长必须在 10 分钟以内");
        }
        ObjectNode declaration = CourseJson.mapper().createObjectNode();
        declaration.put("sha256", LedgerCrypto.sha256Hex(bytes));
        declaration.put("durationSeconds", inspection.durationSeconds());
        declaration.put("volume", volume);
        declaration.put("rightsConfirmed", true);
        declaration.put("scope", useScope);
        declaration.put("rightsStatement", "我确认有权将此背景音乐用于课程 " + courseId + "，范围为：" + useScope
            + "。这是本人权利自声明，平台尚未核验音乐许可。");
        declaration.put("confirmedBy", course.getCreateBy().toString());
        declaration.put("confirmedAt", Instant.now().toString());
        declaration.put("displayName", Texts.truncate(file.getOriginalFilename() == null ? "背景音乐" : file.getOriginalFilename(), 200));
        String objectKey = "kgf/background-music/" + course.getTenantId() + "/" + courseId + "/" + UUID.randomUUID();
        List<KgfMedia> previous = new ArrayList<>();
        BackgroundMusicVo[] result = new BackgroundMusicVo[1];
        try {
            store.put(objectKey, bytes, contentType);
            tx.executeWithoutResult(status -> {
                KgfCourse latest = requireOwned(courseId, true);
                requireEditable(latest);
                previous.addAll(mediaMapper.selectList(musicRows(latest).last("FOR UPDATE")));
                KgfMedia row = new KgfMedia();
                row.setTenantId(latest.getTenantId()); row.setCreateBy(latest.getCreateBy());
                row.setCourseId(courseId); row.setKind(KgfMedia.BGM); row.setObjectKey(objectKey);
                row.setContentType(contentType); row.setDurationMs(Math.toIntExact(inspection.durationSeconds() * 1000));
                row.setMetaJson(declaration.toString());
                if (mediaMapper.insert(row) != 1 || row.getId() == null) throw new ServiceException("背景音乐保存失败，请重试");
                ObjectNode snapshot = declaration.deepCopy();
                snapshot.put("mediaId", row.getId().toString());
                int updated = courseMapper.update(null, new LambdaUpdateWrapper<KgfCourse>()
                    .eq(KgfCourse::getId, courseId).eq(KgfCourse::getTenantId, latest.getTenantId())
                    .eq(KgfCourse::getCreateBy, latest.getCreateBy()).in(KgfCourse::getStatus, EDITABLE)
                    .setSql("ext_json = JSON_SET(COALESCE(ext_json, '{}'), '$.backgroundMusic', CAST({0} AS JSON))", snapshot.toString())
                    .set(KgfCourse::getUpdateTime, new Date()));
                if (updated != 1) throw new ServiceException("课程状态已变化，请刷新后重试");
                if (!previous.isEmpty()) mediaMapper.delete(musicRows(latest).in(KgfMedia::getId, previous.stream().map(KgfMedia::getId).toList()));
                result[0] = toVo(courseId, snapshot);
            });
        } catch (RuntimeException failure) {
            cleanup(objectKey, courseId, "新对象回收");
            throw failure;
        }
        previous.forEach(row -> cleanup(row.getObjectKey(), courseId, "旧对象清理"));
        return result[0];
    }

    public BackgroundMusicVo get(Long courseId) {
        KgfCourse course = requireOwned(courseId, false);
        JsonNode snapshot = snapshot(course);
        if (snapshot == null) return null;
        KgfMedia row = mediaMapper.selectById(snapshot.path("mediaId").asLong());
        if (!isCurrentMusic(course, row)) throw new ServiceException("背景音乐记录不一致，请重新上传");
        return toVo(courseId, snapshot);
    }

    public KgfPublicService.MediaPayload content(Long courseId) {
        KgfCourse course = requireOwned(courseId, false);
        JsonNode snapshot = snapshot(course);
        if (snapshot == null) throw new ServiceException("课程未设置背景音乐");
        KgfMedia row = mediaMapper.selectById(snapshot.path("mediaId").asLong());
        if (!isCurrentMusic(course, row)) throw new ServiceException("背景音乐记录不一致");
        return new KgfPublicService.MediaPayload(store.get(row.getObjectKey()), row.getContentType());
    }

    public void remove(Long courseId) {
        List<KgfMedia> previous = new ArrayList<>();
        tx.executeWithoutResult(status -> {
            KgfCourse course = requireOwned(courseId, true);
            requireEditable(course);
            previous.addAll(mediaMapper.selectList(musicRows(course).last("FOR UPDATE")));
            int updated = courseMapper.update(null, new LambdaUpdateWrapper<KgfCourse>()
                .eq(KgfCourse::getId, courseId).eq(KgfCourse::getTenantId, course.getTenantId())
                .eq(KgfCourse::getCreateBy, course.getCreateBy()).in(KgfCourse::getStatus, EDITABLE)
                .setSql("ext_json = JSON_REMOVE(COALESCE(ext_json, '{}'), '$.backgroundMusic')")
                .set(KgfCourse::getUpdateTime, new Date()));
            if (updated != 1) throw new ServiceException("课程状态已变化，请刷新后重试");
            mediaMapper.delete(musicRows(course));
        });
        previous.forEach(row -> cleanup(row.getObjectKey(), courseId, "移除对象清理"));
    }

    static JsonNode snapshot(KgfCourse course) {
        JsonNode ext = CourseJson.readOrNull(course.getExtJson());
        JsonNode music = ext == null ? null : ext.path(EXT_FIELD);
        return music != null && music.isObject() ? music : null;
    }

    static boolean isCurrentMusic(KgfCourse course, KgfMedia row) {
        JsonNode music = snapshot(course);
        if (music == null || row == null || !KgfMedia.BGM.equals(row.getKind())
            || !Objects.equals(course.getId(), row.getCourseId())
            || course.getTenantId() == null || !course.getTenantId().equals(row.getTenantId())
            || course.getCreateBy() == null || !course.getCreateBy().equals(row.getCreateBy())
            || !Objects.equals(music.path("mediaId").asLong(-1), row.getId())
            || !music.path("rightsConfirmed").asBoolean(false)
            || music.path("scope").asText().isBlank()
            || music.path("confirmedBy").asLong(-1) != course.getCreateBy()) return false;
        ObjectNode declaration = ((ObjectNode) music).deepCopy();
        declaration.remove("mediaId");
        return declaration.equals(CourseJson.readOrNull(row.getMetaJson()));
    }

    private static BackgroundMusicVo toVo(Long courseId, JsonNode snapshot) {
        return new BackgroundMusicVo(snapshot.path("mediaId").asLong(),
            "/kgf/course/" + courseId + "/background-music/content", snapshot.path("durationSeconds").asLong(),
            snapshot.path("volume").asDouble(0.2), snapshot.path("scope").asText(),
            snapshot.path("rightsStatement").asText(), snapshot.path("displayName").asText());
    }

    private KgfCourse requireOwned(Long id, boolean lock) {
        Long actor = LoginHelper.getUserId();
        String tenant = TenantHelper.getTenantId();
        if (actor == null || actor <= 0 || (TenantHelper.isEnable() && (tenant == null || tenant.isBlank()))) {
            throw new ServiceException("缺少登录用户或租户上下文");
        }
        if (tenant == null || tenant.isBlank()) tenant = "000000";
        if (id == null || id <= 0) throw new ServiceException("课程 ID 无效");
        KgfCourse course = lock ? courseMapper.selectOne(new LambdaQueryWrapper<KgfCourse>()
            .eq(KgfCourse::getId, id).last("FOR UPDATE")) : courseMapper.selectById(id);
        if (course == null || !actor.equals(course.getCreateBy()) || !tenant.equals(course.getTenantId())) {
            throw new ServiceException("课程不存在或无权操作此课程的背景音乐");
        }
        return course;
    }

    private static void requireEditable(KgfCourse course) {
        if (!EDITABLE.contains(course.getStatus())) throw new ServiceException("请先将已发布课程下架；仅待审核、失败或已下架课程可修改背景音乐");
    }

    private static LambdaQueryWrapper<KgfMedia> musicRows(KgfCourse course) {
        return new LambdaQueryWrapper<KgfMedia>().eq(KgfMedia::getCourseId, course.getId())
            .eq(KgfMedia::getTenantId, course.getTenantId()).eq(KgfMedia::getKind, KgfMedia.BGM);
    }

    private void cleanup(String key, Long courseId, String stage) {
        if (key == null || key.isBlank()) return;
        try { store.delete(key); }
        catch (RuntimeException failure) {
            // 对象地址和供应商异常可能包含私有路径，不写入日志。
            log.warn("课程 {} 背景音乐{}失败，需人工核对残留对象", courseId, stage);
        }
    }
}
