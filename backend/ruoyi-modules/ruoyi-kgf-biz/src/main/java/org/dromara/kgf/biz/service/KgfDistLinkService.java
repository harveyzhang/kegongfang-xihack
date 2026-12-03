package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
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
import org.dromara.kgf.ai.support.JsonBlock;
import org.dromara.kgf.biz.domain.KgfChannel;
import org.dromara.kgf.biz.domain.KgfClickEvent;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfDistLink;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.dromara.kgf.biz.domain.KgfOrder;
import org.dromara.kgf.biz.domain.KgfSettlement;
import org.dromara.kgf.biz.domain.bo.DistLinkBo;
import org.dromara.kgf.biz.domain.vo.CopyVo;
import org.dromara.kgf.biz.domain.vo.DistLinkVo;
import org.dromara.kgf.biz.mapper.KgfChannelMapper;
import org.dromara.kgf.biz.mapper.KgfClickEventMapper;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfDistLinkMapper;
import org.dromara.kgf.biz.mapper.KgfLessonMapper;
import org.dromara.kgf.biz.mapper.KgfOrderMapper;
import org.dromara.kgf.biz.mapper.KgfSettlementMapper;
import org.dromara.kgf.biz.support.Codes;
import org.dromara.kgf.biz.support.ComplianceKeywords;
import org.dromara.kgf.biz.support.CourseOutline;
import org.dromara.kgf.biz.support.CourseJson;
import org.dromara.kgf.biz.support.SettlementCalculator;
import org.dromara.kgf.biz.support.Texts;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 分发链接：为已发布课程和达人渠道生成追踪码与分平台推广文案。
 * 文案由 ChatClient（模板 dist.copy）生成，经两道合规（关键词与模型审查）：有阻断级问题则重新生成一次，仍不通过就返回错误、不落库；
 * 合规审查本身出错（不是没审出问题）也拒绝，不放行未审查的文案。AI 调用都在事务之外。
 */
@Service
@RequiredArgsConstructor
public class KgfDistLinkService {

    static final String DIST_COPY = "dist.copy";
    static final List<String> PLATFORMS = List.of("douyin", "xiaohongshu", "shipinhao");
    static final Map<String, String> PLATFORM_LABELS = Map.of("douyin", "抖音文案", "xiaohongshu", "小红书文案", "shipinhao", "视频号文案");
    private static final int ATTEMPTS = 2;
    private static final int TRACK_CODE_ATTEMPTS = 8;
    private static final int MAX_COPY_CHARS = 800;
    private static final int MAX_OUTLINE_CHARS = 1800;

    private final KgfCourseMapper courseMapper;
    private final KgfLessonMapper lessonMapper;
    private final KgfChannelMapper channelMapper;
    private final KgfDistLinkMapper linkMapper;
    private final KgfClickEventMapper clickMapper;
    private final KgfOrderMapper orderMapper;
    private final KgfSettlementMapper settlementMapper;
    private final ChatClient chatClient;
    private final PromptTemplateService prompts;
    private final ComplianceService compliance;

    /** 生成（或取回）课程在某个达人渠道上的分发链接。已有链接且不要求重新生成时直接返回，不再调用 AI。 */
    public DistLinkVo create(Long courseId, DistLinkBo bo) {
        if (bo == null || bo.getChannelId() == null) {
            throw new ServiceException("请选择要分发的渠道 channelId");
        }
        KgfCourse course = courseId == null ? null : courseMapper.selectById(courseId);
        if (course == null) {
            throw new ServiceException("课程不存在");
        }
        if (!KgfCourse.PUBLISHED.equals(course.getStatus())) {
            throw new ServiceException(KgfCourse.OFFLINE.equals(course.getStatus())
                ? "课程已下架，不能生成分发链接" : "课程尚未发布，不能生成分发链接");
        }
        KgfChannel channel = channelMapper.selectById(bo.getChannelId());
        if (channel == null) {
            throw new ServiceException("渠道不存在");
        }
        if (!KgfChannel.PROMOTER.equals(channel.getChannelType())) {
            throw new ServiceException("只有达人渠道可以生成分发链接（网点通过网点码归因）");
        }
        KgfDistLink existing = linkMapper.selectOne(new LambdaQueryWrapper<KgfDistLink>()
            .eq(KgfDistLink::getCourseId, courseId).eq(KgfDistLink::getChannelId, channel.getId()));
        if (existing != null && !bo.isRegenerate()) {
            return view(existing, channel, 0, 0, 0);
        }

        Generated generated = generateCompliantCopy(course);
        String copyJson = copyJson(generated.copy());
        String complianceJson = generated.compliance().toString();
        KgfDistLink link;
        if (existing != null) {
            linkMapper.update(null, new LambdaUpdateWrapper<KgfDistLink>()
                .eq(KgfDistLink::getId, existing.getId())
                .set(KgfDistLink::getCopyJson, copyJson)
                .set(KgfDistLink::getComplianceJson, complianceJson)
                .set(KgfDistLink::getUpdateTime, new Date()));
            existing.setCopyJson(copyJson);
            existing.setComplianceJson(complianceJson);
            link = existing;
        } else {
            link = insertLink(courseId, channel.getId(), copyJson, complianceJson);
        }
        return view(link, channel, 0, 0, 0);
    }

    /** 课程的全部分发链接，含点击数、订单数与达人佣金合计（分）。 */
    public List<DistLinkVo> list(Long courseId) {
        List<KgfDistLink> links = linkMapper.selectList(new LambdaQueryWrapper<KgfDistLink>()
            .eq(KgfDistLink::getCourseId, courseId).orderByDesc(KgfDistLink::getCreateTime).orderByDesc(KgfDistLink::getId));
        if (links.isEmpty()) {
            return List.of();
        }
        Map<Long, KgfChannel> channels = new HashMap<>();
        channelMapper.selectBatchIds(links.stream().map(KgfDistLink::getChannelId).distinct().toList())
            .forEach(c -> channels.put(c.getId(), c));
        List<String> codes = links.stream().map(KgfDistLink::getTrackCode).toList();

        Map<String, Long> clicks = new HashMap<>();
        clickMapper.selectMaps(new QueryWrapper<KgfClickEvent>().select("track_code, COUNT(*) AS cnt")
            .in("track_code", codes).groupBy("track_code"))
            .forEach(row -> clicks.put(String.valueOf(row.get("track_code")), ((Number) row.get("cnt")).longValue()));

        List<KgfOrder> orders = orderMapper.selectList(new LambdaQueryWrapper<KgfOrder>()
            .select(KgfOrder::getId, KgfOrder::getTrackCode).in(KgfOrder::getTrackCode, codes));
        Map<String, Long> orderCounts = orders.stream()
            .collect(Collectors.groupingBy(KgfOrder::getTrackCode, Collectors.counting()));
        Map<Long, String> codeByOrder = orders.stream().collect(Collectors.toMap(KgfOrder::getId, KgfOrder::getTrackCode));
        Map<String, Long> commission = new HashMap<>();
        if (!codeByOrder.isEmpty()) {
            settlementMapper.selectList(new LambdaQueryWrapper<KgfSettlement>()
                .eq(KgfSettlement::getPartyType, SettlementCalculator.PROMOTER)
                .in(KgfSettlement::getOrderId, codeByOrder.keySet()))
                .forEach(s -> commission.merge(codeByOrder.get(s.getOrderId()), (long) s.getAmountFen(), Long::sum));
        }

        List<DistLinkVo> result = new ArrayList<>();
        for (KgfDistLink link : links) {
            result.add(view(link, channels.get(link.getChannelId()), clicks.getOrDefault(link.getTrackCode(), 0L),
                orderCounts.getOrDefault(link.getTrackCode(), 0L), commission.getOrDefault(link.getTrackCode(), 0L)));
        }
        return result;
    }

    // ---- 文案生成与合规 ----

    /** 一次通过合规的结果：文案与两道关的结论。 */
    record Generated(Map<String, String> copy, ObjectNode compliance) {
    }

    private Generated generateCompliantCopy(KgfCourse course) {
        String outline = outline(course.getId());
        String lastProblem = "文案生成失败";
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            Map<String, String> copy;
            try {
                copy = generateCopy(course, outline);
            } catch (CopyFormatException e) {
                lastProblem = e.getMessage();
                continue;
            }
            Map<String, String> byLocation = new LinkedHashMap<>();
            PLATFORMS.forEach(p -> byLocation.put(PLATFORM_LABELS.get(p), copy.get(p)));
            ObjectNode check = compliance.checkTexts(byLocation);
            if (check.has("judgeError")) {
                throw new ServiceException("文案合规审查暂时不可用，请稍后再试：" + check.get("judgeError").asText());
            }
            String block = firstBlock(check);
            if (block == null) {
                return new Generated(copy, check);
            }
            lastProblem = "推广文案未通过合规检查（已重新生成一次仍有阻断问题）：" + block;
        }
        throw new ServiceException(lastProblem);
    }

    private Map<String, String> generateCopy(KgfCourse course, String outline) {
        RenderedPrompt prompt = prompts.render(DIST_COPY, Map.of("title", course.getTitle(),
            "summary", course.getSummary() == null ? "" : course.getSummary(), "outline", outline));
        ChatResult result = chatClient.chat(AiCallMeta.prompt(DIST_COPY, prompt),
            new ChatRequest(List.of(ChatMessage.user(prompt.text())), 0.7, null, false));
        return parseCopy(result.content());
    }

    /** 从模型输出里取三个平台的文案；缺少任何一个、或为空，视为格式不合格。 */
    static Map<String, String> parseCopy(String content) {
        JsonNode root;
        try {
            root = CourseJson.mapper().readTree(JsonBlock.extractObject(content));
        } catch (Exception e) {
            throw new CopyFormatException("文案生成结果无法解析");
        }
        Map<String, String> copy = new LinkedHashMap<>();
        for (String platform : PLATFORMS) {
            String text = root.path(platform).asText("").strip();
            if (text.isEmpty()) {
                throw new CopyFormatException("文案生成结果缺少「" + PLATFORM_LABELS.get(platform) + "」");
            }
            copy.put(platform, Texts.truncate(text, MAX_COPY_CHARS));
        }
        return copy;
    }

    /** 文案格式不合格（不是合规问题）。 */
    static final class CopyFormatException extends RuntimeException {

        CopyFormatException(String message) {
            super(message);
        }
    }

    /** 第一条阻断级问题的说明；没有则 null。 */
    static String firstBlock(ObjectNode check) {
        for (JsonNode issue : check.path("issues")) {
            if (ComplianceKeywords.BLOCK.equals(issue.path("level").asText())) {
                String reason = issue.path("reason").asText("");
                String excerpt = issue.path("excerpt").asText("");
                return reason.isEmpty() ? excerpt : reason + (excerpt.isEmpty() ? "" : "：" + excerpt);
            }
        }
        return null;
    }

    /** 课程大纲：每课一行「第 n 课 标题：知识点；知识点」。 */
    private String outline(Long courseId) {
        return CourseOutline.of(lessonMapper.selectList(new LambdaQueryWrapper<KgfLesson>()
            .eq(KgfLesson::getCourseId, courseId).eq(KgfLesson::getLang, "zh").orderByAsc(KgfLesson::getSeq)), MAX_OUTLINE_CHARS);
    }

    // ---- 落库与视图 ----

    private KgfDistLink insertLink(Long courseId, Long channelId, String copyJson, String complianceJson) {
        for (int attempt = 0; attempt < TRACK_CODE_ATTEMPTS; attempt++) {
            KgfDistLink link = new KgfDistLink();
            link.setCourseId(courseId);
            link.setChannelId(channelId);
            link.setTrackCode(Codes.random());
            link.setCopyJson(copyJson);
            link.setComplianceJson(complianceJson);
            try {
                linkMapper.insert(link);
                return link;
            } catch (DuplicateKeyException e) {
                // 追踪码撞了换一个；如果是同一课程同一渠道被并发创建了，直接取回已有的那条
                KgfDistLink raced = linkMapper.selectOne(new LambdaQueryWrapper<KgfDistLink>()
                    .eq(KgfDistLink::getCourseId, courseId).eq(KgfDistLink::getChannelId, channelId));
                if (raced != null) {
                    return raced;
                }
            }
        }
        throw new ServiceException("生成追踪码失败，请重试");
    }

    private static String copyJson(Map<String, String> copy) {
        ObjectNode node = CourseJson.mapper().createObjectNode();
        PLATFORMS.forEach(p -> node.put(p, copy.get(p)));
        return node.toString();
    }

    static DistLinkVo view(KgfDistLink link, KgfChannel channel, long clicks, long orders, long commissionFen) {
        JsonNode copy = CourseJson.readOrNull(link.getCopyJson());
        CopyVo copyVo = new CopyVo(text(copy, "douyin"), text(copy, "xiaohongshu"), text(copy, "shipinhao"));
        JsonNode complianceNode = CourseJson.readOrNull(link.getComplianceJson());
        return new DistLinkVo(link.getId(), link.getCourseId(), link.getChannelId(),
            channel == null ? "" : channel.getName(), channel == null || channel.getPlatform() == null ? "" : channel.getPlatform(),
            link.getTrackCode(), "/p/course/" + link.getCourseId() + "?ref=" + link.getTrackCode(), copyVo,
            complianceNode == null ? CourseJson.mapper().createObjectNode() : complianceNode, clicks, orders, commissionFen,
            link.getCreateTime());
    }

    private static String text(JsonNode node, String field) {
        return node == null ? "" : node.path(field).asText("");
    }
}
