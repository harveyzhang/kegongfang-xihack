package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.ai.minimax.VoiceCatalogClient;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfCourseAssetRef;
import org.dromara.kgf.biz.domain.vo.VoiceCatalogVo;
import org.dromara.kgf.biz.domain.vo.VoiceVo;
import org.dromara.kgf.biz.mapper.KgfCourseAssetRefMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 所有声音选择共用的授权解析器；供应商账户目录中的私人音色不属于平台系统白名单。 */
@Service
@RequiredArgsConstructor
public class KgfVoiceResolver {
    private final KgfVoiceProfileService profiles;
    private final VoiceCatalogClient catalog;
    private final KgfMediaAssetService assets;
    private final KgfCourseAssetRefMapper refs;
    private volatile long catalogTime;
    private volatile Map<String, VoiceVo> systemVoices = Map.of();

    public record Selection(String id, String providerVoiceId, Long profileId, Long assetId,
                            Integer assetVersion, Long consentId) {
        public String evidence() {
            return profileId == null ? id + "|" + providerVoiceId
                : id + "|" + assetId + "|" + assetVersion + "|" + consentId;
        }
    }

    public Selection resolve(String requested, String lang, String tenant, Long owner) {
        if (!List.of("zh", "en", "ja").contains(lang)) throw new ServiceException("声音语言只支持中文、英文和日语");
        String id = requested == null ? "" : requested.trim();
        if (id.isEmpty()) id = "female-default";
        if (id.startsWith("personal:")) {
            long profileId;
            try {
                String digits = id.substring("personal:".length());
                if (!digits.matches("[1-9][0-9]{0,18}")) throw new IllegalArgumentException();
                profileId = Long.parseLong(digits);
            } catch (RuntimeException failure) { throw new ServiceException("个人音色编号无效"); }
            var profile = profiles.requireUsable(profileId, tenant, owner);
            return new Selection(id, profile.getProviderVoiceId(), profile.getId(), profile.getAssetId(),
                profile.getAssetVersion(), profile.getConsentId());
        }
        var preset = KgfAvatarService.voicePreset(id);
        if (preset != null) return new Selection(id, preset.voiceId(lang), null, null, null, null);
        boolean builtIn = KgfAvatarService.VOICES.stream().anyMatch(p -> p.voiceIds().containsValue(requested));
        if (builtIn || systemVoices().containsKey(id)) return new Selection(id, id, null, null, null, null);
        throw new ServiceException("该声音不在可用系统音色或本人已授权音色中，请刷新目录");
    }

    public Selection forCurrentCourse(KgfCourse course, String selected, String lang) {
        String tenant = KgfVoiceProfileService.tenant();
        Long owner = KgfVoiceProfileService.actor();
        if (!Objects.equals(tenant, course.getTenantId())) {
            throw new ServiceException("无权修改此课程的声音");
        }
        // 系统音色沿用课程管理权限；个人声音只能由本人用于本人课程。
        if (selected != null && selected.trim().startsWith("personal:") && !Objects.equals(owner, course.getCreateBy())) {
            throw new ServiceException("个人音色只能用于本人创建的课程");
        }
        return resolve(selected, lang, tenant, owner);
    }

    public Selection forCourse(KgfCourse course, String lang) {
        Selection selected = resolve(KgfAudioService.voiceProfileId(course), lang, course.getTenantId(), course.getCreateBy());
        if (selected.profileId() != null) {
            KgfCourseAssetRef ref = refs.selectOne(new LambdaQueryWrapper<KgfCourseAssetRef>()
                .eq(KgfCourseAssetRef::getTenantId, course.getTenantId()).eq(KgfCourseAssetRef::getCourseId, course.getId())
                .eq(KgfCourseAssetRef::getRole, "voice"));
            if (ref == null || !Objects.equals(course.getTenantId(), ref.getTenantId())
                || !Objects.equals(course.getId(), ref.getCourseId()) || !"active".equals(ref.getStatus())
                || !Objects.equals(selected.assetId(), ref.getAssetId()) || !Objects.equals(selected.assetVersion(), ref.getAssetVersion())) {
                throw new ServiceException("个人音色与课程源素材绑定不一致，请重新试听并确认");
            }
        }
        return selected;
    }

    public void bindConfirmed(KgfCourse course, Selection selected) {
        if (selected.profileId() != null) {
            profiles.requireUsableLocked(selected.profileId(), course.getTenantId(), course.getCreateBy());
            assets.bindVoiceProfileSource(course.getId(), selected.assetId());
        } else if (KgfAudioService.voiceProfileId(course).startsWith("personal:")) {
            assets.unbindCourseAsset(course.getId(), "voice");
        }
    }

    public Selection forCourseLocked(KgfCourse course, String lang) {
        Selection selected = forCourse(course, lang);
        if (selected.profileId() != null) profiles.requireUsableLocked(selected.profileId(), course.getTenantId(), course.getCreateBy());
        return selected;
    }

    public VoiceCatalogVo catalogForCurrent() {
        Map<String, VoiceVo> available = new LinkedHashMap<>(systemVoices());
        KgfAvatarService.VOICES.forEach(v -> available.putIfAbsent(v.id(), new VoiceVo(v.id(), v.label(), v.gender())));
        profiles.list().stream().filter(p -> p.canUse()).forEach(p -> available.put("personal:" + p.id(),
            new VoiceVo("personal:" + p.id(), p.label(), "", "personal", "voice_cloning")));
        return new VoiceCatalogVo(new ArrayList<>(available.values()), "system+personal",
            systemVoices.isEmpty() ? "系统音色目录暂不可用，当前保留平台预设与本人可用音色" : "");
    }

    private Map<String, VoiceVo> systemVoices() {
        long now = System.currentTimeMillis();
        if (now - catalogTime < 60_000) return systemVoices;
        synchronized (this) {
            if (now - catalogTime < 60_000) return systemVoices;
            Map<String, VoiceVo> result = new LinkedHashMap<>();
            try {
                for (var voice : catalog.list()) {
                    if ("system".equals(voice.type())) result.put(voice.id(), new VoiceVo(voice.id(), voice.label(), "", "minimax", "system"));
                }
                systemVoices = Map.copyOf(result);
            } catch (RuntimeException failure) {
                // 暂时不可用时保留已核实的系统白名单，不把账户克隆音色或任意 ID 放入回退目录。
            }
            catalogTime = now;
            return systemVoices;
        }
    }
}
