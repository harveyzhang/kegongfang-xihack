package org.dromara.kgf.biz.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.ai.minimax.ChatClient;
import org.dromara.kgf.ai.minimax.chat.ChatRequest;
import org.dromara.kgf.ai.minimax.chat.ChatResult;
import org.dromara.kgf.ai.prompt.PromptTemplateService;
import org.dromara.kgf.ai.prompt.RenderedPrompt;
import org.dromara.kgf.biz.domain.KgfChannel;
import org.dromara.kgf.biz.domain.KgfClickEvent;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfDistLink;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.dromara.kgf.biz.domain.KgfOrder;
import org.dromara.kgf.biz.domain.KgfSettlement;
import org.dromara.kgf.biz.domain.bo.DistLinkBo;
import org.dromara.kgf.biz.domain.vo.DistLinkVo;
import org.dromara.kgf.biz.mapper.KgfChannelMapper;
import org.dromara.kgf.biz.mapper.KgfClickEventMapper;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfDistLinkMapper;
import org.dromara.kgf.biz.mapper.KgfLessonMapper;
import org.dromara.kgf.biz.mapper.KgfOrderMapper;
import org.dromara.kgf.biz.mapper.KgfSettlementMapper;
import org.dromara.kgf.biz.support.CourseJson;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 分发链接：AI 分平台文案经两道合规；阻断重试一次；审查出错拒绝；已有链接不重复调用 AI。 */
@Tag("dev")
class DistLinkServiceTest {

    private static final String GOOD = "{\"douyin\":\"新员工第一天不知道从哪学起？这门 AI 讲师的微课，三节讲清开店准备到闭店，点链接开始学习。\","
        + "\"xiaohongshu\":\"门店新人上手清单\\n开店前后每天要做的事，按节学习，点链接查看。\","
        + "\"shipinhao\":\"推荐给门店新同事的一门入门微课，由 AI 讲师讲解，欢迎转发学习。\"}";

    private final KgfCourseMapper courseMapper = mock(KgfCourseMapper.class);
    private final KgfLessonMapper lessonMapper = mock(KgfLessonMapper.class);
    private final KgfChannelMapper channelMapper = mock(KgfChannelMapper.class);
    private final KgfDistLinkMapper linkMapper = mock(KgfDistLinkMapper.class);
    private final KgfClickEventMapper clickMapper = mock(KgfClickEventMapper.class);
    private final KgfOrderMapper orderMapper = mock(KgfOrderMapper.class);
    private final KgfSettlementMapper settlementMapper = mock(KgfSettlementMapper.class);
    private final ChatClient chatClient = mock(ChatClient.class);
    private final PromptTemplateService prompts = mock(PromptTemplateService.class);
    private final ComplianceService compliance = mock(ComplianceService.class);

    private KgfCourse course;
    private KgfChannel channel;
    private KgfDistLinkService service;

    @BeforeAll
    static void registerTables() {
        MpTestSupport.initTables(KgfCourse.class, KgfLesson.class, KgfChannel.class, KgfDistLink.class,
            KgfClickEvent.class, KgfOrder.class, KgfSettlement.class);
    }

    @BeforeEach
    void setUp() {
        course = new KgfCourse();
        course.setId(5L);
        course.setTitle("门店新员工操作规范");
        course.setSummary("从开店准备到闭店的入门微课。");
        course.setStatus(KgfCourse.PUBLISHED);
        when(courseMapper.selectById(any(Serializable.class))).thenAnswer(inv -> course);

        KgfLesson lesson = new KgfLesson();
        lesson.setSeq(1);
        lesson.setTitle("开店准备");
        lesson.setKeyPointsJson("[{\"text\":\"提前到岗打卡\",\"anchors\":[\"P1\"]},{\"text\":\"检查灭火器\",\"anchors\":[\"P2\"]}]");
        when(lessonMapper.selectList(any())).thenReturn(List.of(lesson));

        channel = new KgfChannel();
        channel.setId(11L);
        channel.setChannelType(KgfChannel.PROMOTER);
        channel.setName("小课达人阿梨");
        channel.setPlatform("douyin");
        when(channelMapper.selectById(any(Serializable.class))).thenAnswer(inv -> channel);

        when(prompts.render(eq("dist.copy"), anyMap())).thenReturn(new RenderedPrompt("dist.copy", 1, "提示词"));
        when(chatClient.chat(any(), any(ChatRequest.class))).thenReturn(chatResult(GOOD));
        when(compliance.checkTexts(anyMap())).thenReturn(passing());
        when(linkMapper.insert(any(KgfDistLink.class))).thenReturn(1);

        service = new KgfDistLinkService(courseMapper, lessonMapper, channelMapper, linkMapper, clickMapper, orderMapper,
            settlementMapper, chatClient, prompts, compliance);
    }

    private static ChatResult chatResult(String content) {
        return new ChatResult(content, null, "stop", 100, 200, false);
    }

    private static ObjectNode passing() {
        ObjectNode node = CourseJson.mapper().createObjectNode();
        node.put("available", true);
        node.put("blocked", false);
        node.putArray("issues");
        return node;
    }

    private static ObjectNode blocked(String reason) {
        ObjectNode node = passing();
        node.put("blocked", true);
        ObjectNode issue = node.withArray("issues").addObject();
        issue.put("source", "keyword");
        issue.put("level", "block");
        issue.put("reason", reason);
        issue.put("excerpt", "保证疗效");
        return node;
    }

    private static DistLinkBo bo(long channelId, boolean regenerate) {
        DistLinkBo bo = new DistLinkBo();
        bo.setChannelId(channelId);
        bo.setRegenerate(regenerate);
        return bo;
    }

    @Test
    void createsALinkWithThreePlatformCopiesAndTheComplianceResult() {
        DistLinkVo vo = service.create(5L, bo(11L, false));

        assertEquals(8, vo.trackCode().length());
        assertEquals("/p/course/5?ref=" + vo.trackCode(), vo.url());
        assertTrue(vo.copy().douyin().contains("AI 讲师"));
        assertTrue(vo.copy().xiaohongshu().startsWith("门店新人上手清单\n"));
        assertFalse(vo.copy().shipinhao().isBlank());
        assertFalse(vo.compliance().path("blocked").asBoolean());
        assertEquals("小课达人阿梨", vo.channelName());
        assertEquals("douyin", vo.platform());
        assertEquals(0, vo.clickCount());

        ArgumentCaptor<KgfDistLink> saved = ArgumentCaptor.forClass(KgfDistLink.class);
        verify(linkMapper).insert(saved.capture());
        assertEquals(5L, saved.getValue().getCourseId());
        assertEquals(11L, saved.getValue().getChannelId());
        assertEquals(vo.trackCode(), saved.getValue().getTrackCode());
        assertTrue(saved.getValue().getCopyJson().contains("\"douyin\""));
        verify(chatClient, times(1)).chat(any(), any(ChatRequest.class));
        // 两道关检查的文本按平台标注位置
        ArgumentCaptor<Map<String, String>> texts = ArgumentCaptor.forClass(Map.class);
        verify(compliance).checkTexts(texts.capture());
        assertEquals(List.of("抖音文案", "小红书文案", "视频号文案"), List.copyOf(texts.getValue().keySet()));
    }

    @Test
    void promptCarriesTheCourseTitleSummaryAndOutline() {
        service.create(5L, bo(11L, false));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> vars = ArgumentCaptor.forClass(Map.class);
        verify(prompts).render(eq("dist.copy"), vars.capture());
        assertEquals("门店新员工操作规范", vars.getValue().get("title"));
        assertEquals("从开店准备到闭店的入门微课。", vars.getValue().get("summary"));
        assertEquals("第 1 课 开店准备：提前到岗打卡；检查灭火器", vars.getValue().get("outline"));
    }

    @Test
    void anExistingLinkIsReturnedWithoutCallingTheModelAgain() {
        KgfDistLink existing = new KgfDistLink();
        existing.setId(9L);
        existing.setCourseId(5L);
        existing.setChannelId(11L);
        existing.setTrackCode("EXIST234");
        existing.setCopyJson(GOOD);
        existing.setComplianceJson("{\"blocked\":false,\"issues\":[]}");
        when(linkMapper.selectOne(any())).thenReturn(existing);

        DistLinkVo vo = service.create(5L, bo(11L, false));

        assertEquals("EXIST234", vo.trackCode());
        assertTrue(vo.copy().douyin().startsWith("新员工"));
        verifyNoInteractions(chatClient, compliance);
        verify(linkMapper, never()).insert(any(KgfDistLink.class));
    }

    @Test
    void regenerateKeepsTheTrackCodeAndReplacesTheCopy() {
        KgfDistLink existing = new KgfDistLink();
        existing.setId(9L);
        existing.setCourseId(5L);
        existing.setChannelId(11L);
        existing.setTrackCode("EXIST234");
        existing.setCopyJson("{}");
        when(linkMapper.selectOne(any())).thenReturn(existing);

        DistLinkVo vo = service.create(5L, bo(11L, true));

        assertEquals("EXIST234", vo.trackCode());
        assertTrue(vo.copy().douyin().contains("AI 讲师"));
        verify(linkMapper).update(any(), any());
        verify(linkMapper, never()).insert(any(KgfDistLink.class));
    }

    @Test
    void aBlockedCopyIsRegeneratedOnceAndAcceptedIfTheSecondOneIsClean() {
        when(compliance.checkTexts(anyMap())).thenReturn(blocked("命中阻断关键词「疗效」"), passing());

        DistLinkVo vo = service.create(5L, bo(11L, false));

        assertEquals(8, vo.trackCode().length());
        verify(chatClient, times(2)).chat(any(), any(ChatRequest.class));
        verify(compliance, times(2)).checkTexts(anyMap());
    }

    @Test
    void aCopyThatIsBlockedTwiceReturnsTheErrorAndSavesNothing() {
        when(compliance.checkTexts(anyMap())).thenReturn(blocked("命中阻断关键词「疗效」"));

        ServiceException e = assertThrows(ServiceException.class, () -> service.create(5L, bo(11L, false)));

        assertTrue(e.getMessage().startsWith("推广文案未通过合规检查"), e.getMessage());
        assertTrue(e.getMessage().contains("疗效"));
        verify(chatClient, times(2)).chat(any(), any(ChatRequest.class));
        verify(linkMapper, never()).insert(any(KgfDistLink.class));
    }

    @Test
    void ifTheComplianceReviewItselfFailsTheCopyIsNotLetThrough() {
        ObjectNode withError = passing();
        withError.put("judgeError", "AI 接口调用失败 [1000]");
        when(compliance.checkTexts(anyMap())).thenReturn(withError);

        ServiceException e = assertThrows(ServiceException.class, () -> service.create(5L, bo(11L, false)));

        assertTrue(e.getMessage().startsWith("文案合规审查暂时不可用"));
        verify(chatClient, times(1)).chat(any(), any(ChatRequest.class));
        verify(linkMapper, never()).insert(any(KgfDistLink.class));
    }

    @Test
    void malformedModelOutputIsRetriedOnceAndThenReported() {
        when(chatClient.chat(any(), any(ChatRequest.class))).thenReturn(chatResult("{\"douyin\":\"只有一条\"}"));

        ServiceException e = assertThrows(ServiceException.class, () -> service.create(5L, bo(11L, false)));

        assertEquals("文案生成结果缺少「小红书文案」", e.getMessage());
        verify(chatClient, times(2)).chat(any(), any(ChatRequest.class));
        verifyNoInteractions(compliance);
    }

    @Test
    void theCopyParserAcceptsFencedJsonAndRejectsMissingPlatforms() {
        Map<String, String> copy = KgfDistLinkService.parseCopy("```json\n" + GOOD + "\n```");
        assertEquals(List.of("douyin", "xiaohongshu", "shipinhao"), List.copyOf(copy.keySet()));
        assertThrows(KgfDistLinkService.CopyFormatException.class, () -> KgfDistLinkService.parseCopy("不是 JSON"));
        assertThrows(KgfDistLinkService.CopyFormatException.class,
            () -> KgfDistLinkService.parseCopy("{\"douyin\":\"a\",\"xiaohongshu\":\" \",\"shipinhao\":\"c\"}"));
        assertEquals(800, KgfDistLinkService.parseCopy("{\"douyin\":\"" + "长".repeat(900)
            + "\",\"xiaohongshu\":\"b\",\"shipinhao\":\"c\"}").get("douyin").length());
    }

    @Test
    void onlyPublishedCoursesAndPromoterChannelsCanHaveLinks() {
        course.setStatus(KgfCourse.REVIEW);
        assertEquals("课程尚未发布，不能生成分发链接", assertThrows(ServiceException.class, () -> service.create(5L, bo(11L, false))).getMessage());
        course.setStatus(KgfCourse.OFFLINE);
        assertEquals("课程已下架，不能生成分发链接", assertThrows(ServiceException.class, () -> service.create(5L, bo(11L, false))).getMessage());
        course.setStatus(KgfCourse.PUBLISHED);
        channel.setChannelType(KgfChannel.OUTLET);
        assertTrue(assertThrows(ServiceException.class, () -> service.create(5L, bo(11L, false))).getMessage().contains("只有达人渠道"));
        channel = null;
        assertEquals("渠道不存在", assertThrows(ServiceException.class, () -> service.create(5L, bo(11L, false))).getMessage());
        course = null;
        assertEquals("课程不存在", assertThrows(ServiceException.class, () -> service.create(5L, bo(11L, false))).getMessage());
        assertEquals("请选择要分发的渠道 channelId", assertThrows(ServiceException.class, () -> service.create(5L, new DistLinkBo())).getMessage());
        verifyNoInteractions(chatClient, compliance);
    }
}
