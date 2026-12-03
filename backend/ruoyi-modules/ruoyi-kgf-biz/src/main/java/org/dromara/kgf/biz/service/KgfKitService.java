package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.ai.minimax.ChatClient;
import org.dromara.kgf.ai.minimax.chat.ChatMessage;
import org.dromara.kgf.ai.minimax.chat.ChatRequest;
import org.dromara.kgf.ai.minimax.chat.ChatResult;
import org.dromara.kgf.ai.prompt.PromptTemplateService;
import org.dromara.kgf.ai.prompt.RenderedPrompt;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.biz.domain.KgfChannel;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfKitClaim;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.dromara.kgf.biz.domain.KgfTrainingKit;
import org.dromara.kgf.biz.domain.vo.ClaimVo;
import org.dromara.kgf.biz.domain.vo.KitVo;
import org.dromara.kgf.biz.mapper.KgfChannelMapper;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfKitClaimMapper;
import org.dromara.kgf.biz.mapper.KgfLessonMapper;
import org.dromara.kgf.biz.mapper.KgfTrainingKitMapper;
import org.dromara.kgf.biz.support.CourseJson;
import org.dromara.kgf.biz.support.CourseOutline;
import org.dromara.kgf.biz.support.TrainingKitBuilder;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 实训包：由已发布课程的中文课节生成教案与练习，教师指南由 ChatClient 按模板 kit.guide 生成；网点领取与领取记录。
 * 每个课程版本一份（重新生成覆盖内容，已有领取记录保留）。AI 调用在事务之外。
 */
@Service
@RequiredArgsConstructor
public class KgfKitService {

    static final String KIT_GUIDE = "kit.guide";
    private static final int ATTEMPTS = 2;
    private static final int MAX_OUTLINE_CHARS = 2400;

    private final KgfCourseMapper courseMapper;
    private final KgfLessonMapper lessonMapper;
    private final KgfTrainingKitMapper kitMapper;
    private final KgfKitClaimMapper claimMapper;
    private final KgfChannelMapper channelMapper;
    private final ChatClient chatClient;
    private final PromptTemplateService prompts;

    /** 生成课程当前版本的实训包；已有且不要求重新生成时直接返回，不再调用 AI。 */
    public KitVo generate(Long courseId, boolean regenerate) {
        KgfCourse course = courseId == null ? null : courseMapper.selectById(courseId);
        if (course == null) {
            throw new ServiceException("课程不存在");
        }
        if (!KgfCourse.PUBLISHED.equals(course.getStatus())) {
            throw new ServiceException("只有已发布的课程可以生成实训包");
        }
        int version = course.getVersion() == null ? 0 : course.getVersion();
        KgfTrainingKit existing = kitMapper.selectOne(new LambdaQueryWrapper<KgfTrainingKit>()
            .eq(KgfTrainingKit::getCourseId, courseId).eq(KgfTrainingKit::getVersion, version));
        if (existing != null && !regenerate) {
            return view(existing, course.getTitle());
        }

        List<KgfLesson> lessons = lessonMapper.selectList(new LambdaQueryWrapper<KgfLesson>()
            .eq(KgfLesson::getCourseId, courseId).eq(KgfLesson::getLang, "zh").orderByAsc(KgfLesson::getSeq));
        if (lessons.isEmpty()) {
            throw new ServiceException("课程没有中文课节，不能生成实训包");
        }
        ObjectNode guide = generateGuide(course, lessons);
        ObjectNode content = TrainingKitBuilder.assemble(course.getTitle(), version,
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")), lessons, guide);

        KgfTrainingKit kit = existing;
        if (kit != null) {
            kitMapper.update(null, new LambdaUpdateWrapper<KgfTrainingKit>()
                .eq(KgfTrainingKit::getId, kit.getId())
                .set(KgfTrainingKit::getContentJson, content.toString())
                .set(KgfTrainingKit::getUpdateTime, new Date()));
            kit.setContentJson(content.toString());
        } else {
            kit = new KgfTrainingKit();
            kit.setCourseId(courseId);
            kit.setVersion(version);
            kit.setContentJson(content.toString());
            try {
                kitMapper.insert(kit);
            } catch (DuplicateKeyException e) {
                // 并发的另一个请求先生成了：用它的
                kit = kitMapper.selectOne(new LambdaQueryWrapper<KgfTrainingKit>()
                    .eq(KgfTrainingKit::getCourseId, courseId).eq(KgfTrainingKit::getVersion, version));
                if (kit == null) {
                    throw new ServiceException("实训包保存失败，请重试");
                }
            }
        }
        return view(kit, course.getTitle());
    }

    public KitVo get(Long kitId) {
        KgfTrainingKit kit = require(kitId);
        return view(kit, titleOf(kit.getCourseId()));
    }

    /** 课程最新版本的实训包；还没有则 null。 */
    public KitVo latestOf(Long courseId) {
        List<KgfTrainingKit> kits = kitMapper.selectList(new LambdaQueryWrapper<KgfTrainingKit>()
            .eq(KgfTrainingKit::getCourseId, courseId).orderByDesc(KgfTrainingKit::getVersion).last("limit 1"));
        return kits.isEmpty() ? null : view(kits.get(0), titleOf(courseId));
    }

    // ---- 网点领取 ----

    /** claimedBy 是操作人的用户 ID（由控制器取登录人传入）。 */
    public ClaimVo claim(Long kitId, Long outletChannelId, Long claimedBy) {
        KgfTrainingKit kit = require(kitId);
        KgfChannel outlet = outletChannelId == null ? null : channelMapper.selectById(outletChannelId);
        if (outlet == null || !KgfChannel.OUTLET.equals(outlet.getChannelType())) {
            throw new ServiceException("请选择有效的网点");
        }
        KgfKitClaim claim = new KgfKitClaim();
        claim.setKitId(kit.getId());
        claim.setOutletChannelId(outlet.getId());
        claim.setClaimedBy(claimedBy);
        try {
            claimMapper.insert(claim);
        } catch (DuplicateKeyException e) {
            throw new ServiceException("该网点已领取过此实训包");
        }
        return new ClaimVo(claim.getId(), claim.getKitId(), claim.getOutletChannelId(), outlet.getName(),
            claim.getClaimedBy(), claim.getCreateTime());
    }

    public List<ClaimVo> claims(Long kitId) {
        KgfTrainingKit kit = require(kitId);
        List<KgfKitClaim> claims = claimMapper.selectList(new LambdaQueryWrapper<KgfKitClaim>()
            .eq(KgfKitClaim::getKitId, kit.getId()).orderByDesc(KgfKitClaim::getCreateTime).orderByDesc(KgfKitClaim::getId));
        Map<Long, String> names = new HashMap<>();
        if (!claims.isEmpty()) {
            channelMapper.selectBatchIds(claims.stream().map(KgfKitClaim::getOutletChannelId).distinct().toList())
                .forEach(c -> names.put(c.getId(), c.getName()));
        }
        return claims.stream().map(c -> new ClaimVo(c.getId(), c.getKitId(), c.getOutletChannelId(),
            names.getOrDefault(c.getOutletChannelId(), ""), c.getClaimedBy(), c.getCreateTime())).toList();
    }

    // ---- 内部 ----

    /** 调 kit.guide 生成教师指南；格式不合格重试一次，仍不合格则报错、不落库。 */
    private ObjectNode generateGuide(KgfCourse course, List<KgfLesson> lessons) {
        String outline = CourseOutline.of(lessons, MAX_OUTLINE_CHARS);
        TrainingKitBuilder.GuideFormatException last = null;
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            RenderedPrompt prompt = prompts.render(KIT_GUIDE, Map.of("title", course.getTitle(),
                "summary", course.getSummary() == null ? "" : course.getSummary(), "outline", outline));
            ChatResult result = chatClient.chat(AiCallMeta.prompt(KIT_GUIDE, prompt),
                new ChatRequest(List.of(ChatMessage.user(prompt.text())), 0.5, null, false));
            try {
                return TrainingKitBuilder.parseGuide(result.content());
            } catch (TrainingKitBuilder.GuideFormatException e) {
                last = e;
            }
        }
        throw new ServiceException(last == null ? "教师指南生成失败" : last.getMessage() + "，请重试");
    }

    private KgfTrainingKit require(Long kitId) {
        KgfTrainingKit kit = kitId == null ? null : kitMapper.selectById(kitId);
        if (kit == null) {
            throw new ServiceException("实训包不存在");
        }
        return kit;
    }

    private String titleOf(Long courseId) {
        KgfCourse course = courseId == null ? null : courseMapper.selectById(courseId);
        return course == null ? "" : course.getTitle();
    }

    private KitVo view(KgfTrainingKit kit, String courseTitle) {
        JsonNode content = CourseJson.readOrNull(kit.getContentJson());
        long claims = claimMapper.selectCount(new LambdaQueryWrapper<KgfKitClaim>().eq(KgfKitClaim::getKitId, kit.getId()));
        return new KitVo(kit.getId(), kit.getCourseId(), courseTitle, kit.getVersion() == null ? 0 : kit.getVersion(),
            content == null ? CourseJson.mapper().createObjectNode() : content, claims, kit.getCreateTime());
    }
}
