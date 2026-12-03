package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.ai.provider.ImageGeneration;
import org.dromara.kgf.ai.minimax.image.ImageRequest;
import org.dromara.kgf.ai.minimax.image.ImageResult;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.biz.domain.KgfMedia;
import org.dromara.kgf.biz.domain.vo.AvatarVo;
import org.dromara.kgf.biz.domain.vo.VoiceVo;
import org.dromara.kgf.biz.mapper.KgfMediaMapper;
import org.dromara.kgf.biz.support.CourseJson;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

/**
 * 讲师形象预设（kgf_media：course_id = 0、kind = avatar，meta_json 含 gender / label）。
 * 预设是平台级资源，由管理员一次生成，所有租户共用，所以读取时忽略租户条件。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KgfAvatarService {

    static final String FEMALE = "female";
    static final String MALE = "male";
    static final String SCENE = "avatar.image";
    private static final String ASPECT_RATIO = "3:4";
    private static final String STYLE = "写实摄影风格的职业形象照，正面半身像，自然微笑，直视镜头，深蓝色渐变背景，"
        + "柔和的影棚光线，面部清晰，高清画质，画面中不要出现任何文字、水印或标志。";

    /** 一张预设：性别、展示名与生图提示词。顺序即展示顺序，第一张女性预设是新课程的默认形象。 */
    record Preset(String gender, String label, String prompt) {
    }

    /** 一个声音档案覆盖中、英、日三种语言；同一档案的性别必须与形象一致。 */
    record VoicePreset(String id, String gender, String label, Map<String, String> voiceIds) {
        String voiceId(String lang) {
            return voiceIds.get(lang);
        }
    }

    static final List<VoicePreset> VOICES = List.of(
        new VoicePreset("female-default", FEMALE, "女声 · 新闻主播", Map.of(
            "zh", "Chinese (Mandarin)_News_Anchor",
            "en", "English_Graceful_Lady",
            "ja", "Japanese_DependableWoman")),
        new VoicePreset("male-default", MALE, "男声 · 稳重讲师", Map.of(
            "zh", "Chinese (Mandarin)_Gentleman",
            "en", "English_Trustworthy_Man",
            "ja", "Japanese_DominantMan")),
        new VoicePreset("male-gentle", MALE, "男声 · 温和管家", Map.of(
            "zh", "Chinese (Mandarin)_Male_Announcer",
            "en", "English_Diligent_Man",
            "ja", "Japanese_GentleButler")));

    static final List<Preset> PRESETS = List.of(
        new Preset(FEMALE, "知性女讲师", "一位三十岁左右的亚洲女性培训讲师，齐肩黑发，穿深蓝色西装外套和白色衬衫，" + STYLE),
        new Preset(MALE, "稳重男讲师", "一位三十五岁左右的亚洲男性培训讲师，短发，穿深灰色西装和浅蓝色衬衫，" + STYLE),
        new Preset(FEMALE, "亲和女讲师", "一位二十五岁左右的亚洲女性讲师，黑色低马尾，穿藏青色针织开衫和白色内搭，笑容亲和，" + STYLE),
        new Preset(MALE, "干练男讲师", "一位四十岁左右的亚洲男性讲师，戴细框眼镜，穿深蓝色商务夹克和白色衬衫，" + STYLE));

    /** 同一时刻只允许一次生成，避免重复点击生成出多套。 */
    private static final Object GENERATE_LOCK = new Object();

    private final KgfMediaMapper mediaMapper;
    private final ImageGeneration imageClient;
    private final KgfMediaStore mediaStore;
    private final KgfVoiceResolver voiceResolver;

    /** 全部预设，按 PRESETS 的展示顺序（不认识的排在最后）。 */
    public List<KgfMedia> presetRows() {
        List<KgfMedia> rows = TenantHelper.ignore(() -> mediaMapper.selectList(new LambdaQueryWrapper<KgfMedia>()
            .eq(KgfMedia::getCourseId, 0L)
            .eq(KgfMedia::getKind, KgfMedia.AVATAR)
            .orderByAsc(KgfMedia::getId)));
        List<String> order = PRESETS.stream().map(Preset::label).toList();
        List<KgfMedia> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparingInt(row -> {
            int index = order.indexOf(toVo(row).label());
            return index < 0 ? Integer.MAX_VALUE : index;
        }));
        return sorted;
    }

    public List<AvatarVo> presets() {
        return presetRows().stream().map(KgfAvatarService::toVo).toList();
    }

    /** 全部可选声音；前端按所选形象性别过滤。 */
    public List<VoiceVo> voices() {
        return VOICES.stream().map(v -> new VoiceVo(v.id(), v.label(), v.gender())).toList();
    }

    /** 按需读取 MiniMax 账户音色；远端不可用时仍返回平台预置，避免课程创建被目录接口拖垮。 */
    public org.dromara.kgf.biz.domain.vo.VoiceCatalogVo voiceCatalog() {
        return voiceResolver.catalogForCurrent();
    }

    static VoicePreset voicePreset(String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        return VOICES.stream().filter(v -> v.id().equals(id)).findFirst().orElse(null);
    }

    static String defaultVoiceId(String gender) {
        return VOICES.stream().filter(v -> v.gender().equals(gender)).map(VoicePreset::id).findFirst().orElse(null);
    }

    /** 根据平台声音档案和语言得到供应商 voice_id；未知档案返回 null，兼容旧课程。 */
    static String voiceIdFor(String profileId, String lang) {
        VoicePreset preset = voicePreset(profileId);
        if (preset != null) return preset.voiceId(lang);
        return profileId != null && VOICES.stream().anyMatch(v -> v.voiceIds().containsValue(profileId)) ? profileId : null;
    }

    static boolean voiceMatchesGender(String voiceId, String gender) {
        VoicePreset preset = voicePreset(voiceId);
        return preset != null && (gender == null || gender.isBlank() || preset.gender().equals(gender));
    }

    /** 新课程的默认形象：第一张女性预设；还没有预设时为 null。 */
    public Long defaultAvatarId() {
        return presetRows().stream()
            .filter(row -> FEMALE.equals(toVo(row).gender()))
            .map(KgfMedia::getId)
            .findFirst()
            .orElse(null);
    }

    public boolean isPreset(Long mediaId) {
        return mediaId != null && presetRows().stream().anyMatch(row -> mediaId.equals(row.getId()));
    }

    /** 返回预设形象的性别；不存在时返回空字符串。 */
    public String genderOf(Long mediaId) {
        return presetRows().stream().filter(row -> mediaId != null && mediaId.equals(row.getId()))
            .map(KgfAvatarService::toVo).map(AvatarVo::gender).findFirst().orElse("");
    }

    /**
     * 生成缺少的预设（2 男 2 女，每张一次文生图调用，并行进行）；已有的不重复生成，所以重复调用是幂等的。
     * 返回全部预设。部分失败时只返回成功的，再次调用会补齐；一张都没有时报错。
     */
    public List<AvatarVo> generatePresets() {
        synchronized (GENERATE_LOCK) {
            Set<String> have = presets().stream().map(AvatarVo::label).collect(Collectors.toSet());
            List<Preset> missing = PRESETS.stream().filter(p -> !have.contains(p.label())).toList();
            if (missing.isEmpty()) {
                return presets();
            }
            String tenantId = TenantHelper.getTenantId();
            Long userId = LoginHelper.getUserId();
            Long deptId = LoginHelper.getDeptId();
            List<String> errors = new CopyOnWriteArrayList<>();
            try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Future<?>> futures = new ArrayList<>();
                for (Preset preset : missing) {
                    futures.add(pool.submit(() -> {
                        try {
                            TenantHelper.dynamic(tenantId, () -> generateOne(preset, userId, deptId));
                        } catch (RuntimeException e) {
                            log.warn("讲师形象「{}」生成失败: {}", preset.label(), e.getMessage());
                            errors.add(preset.label() + "：" + e.getMessage());
                        }
                    }));
                }
                for (Future<?> future : futures) {
                    try {
                        future.get();
                    } catch (Exception e) {
                        errors.add(String.valueOf(e.getMessage()));
                    }
                }
            }
            List<AvatarVo> all = presets();
            if (all.isEmpty()) {
                throw new ServiceException("讲师形象生成失败：" + (errors.isEmpty() ? "未知原因" : errors.get(0)));
            }
            return all;
        }
    }

    private void generateOne(Preset preset, Long userId, Long deptId) {
        ImageResult result = imageClient.generate(AiCallMeta.scene(SCENE), ImageRequest.of(preset.prompt(), ASPECT_RATIO));
        byte[] bytes = result.images().get(0);
        String extension = extensionOf(bytes);
        String key = "kgf/avatar/preset/" + UUID.randomUUID().toString().replace("-", "") + extension;
        mediaStore.put(key, bytes, contentTypeOf(extension));

        ObjectNode meta = CourseJson.mapper().createObjectNode();
        meta.put("gender", preset.gender());
        meta.put("label", preset.label());
        KgfMedia media = new KgfMedia();
        media.setCourseId(0L);
        media.setKind(KgfMedia.AVATAR);
        media.setObjectKey(key);
        media.setContentType(contentTypeOf(extension));
        media.setMetaJson(meta.toString());
        media.setCreateBy(userId);
        media.setCreateDept(deptId);
        mediaMapper.insert(media);
    }

    /** 按文件头判断图片格式：PNG、WebP，其余按 JPEG。 */
    static String extensionOf(byte[] bytes) {
        if (bytes.length > 8 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
            return ".png";
        }
        if (bytes.length > 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
            && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return ".webp";
        }
        return ".jpg";
    }

    static String contentTypeOf(String extension) {
        return switch (extension) {
            case ".png" -> "image/png";
            case ".webp" -> "image/webp";
            default -> "image/jpeg";
        };
    }

    static AvatarVo toVo(KgfMedia row) {
        JsonNode meta = CourseJson.readOrNull(row.getMetaJson());
        String gender = meta == null ? "" : meta.path("gender").asText("");
        String label = meta == null ? "" : meta.path("label").asText("");
        return new AvatarVo(row.getId(), label, gender);
    }
}
