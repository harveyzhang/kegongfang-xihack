package org.dromara.kgf.biz.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.ai.minimax.ChatClient;
import org.dromara.kgf.ai.minimax.chat.ChatRequest;
import org.dromara.kgf.ai.minimax.chat.ChatResult;
import org.dromara.kgf.ai.prompt.PromptTemplateService;
import org.dromara.kgf.ai.prompt.RenderedPrompt;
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
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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

/** 实训包：由课程 JSON 生成教案与练习、AI 教师指南、重复生成不再调用 AI、网点领取。 */
@Tag("dev")
class KitServiceTest {

    private static final String GUIDE = "{\"overview\":\"帮助新员工掌握开店准备到闭店的基础流程。\","
        + "\"teachingTips\":[\"第一课先演示打卡流程。\",\"第二课带学员做一次清洁检查。\"],"
        + "\"commonMistakes\":[\"忘记检查灭火器\",\"收银后不核对小票\"],"
        + "\"assessment\":\"用随堂测验与情景演练检查掌握情况。\"}";

    private final KgfCourseMapper courseMapper = mock(KgfCourseMapper.class);
    private final KgfLessonMapper lessonMapper = mock(KgfLessonMapper.class);
    private final KgfTrainingKitMapper kitMapper = mock(KgfTrainingKitMapper.class);
    private final KgfKitClaimMapper claimMapper = mock(KgfKitClaimMapper.class);
    private final KgfChannelMapper channelMapper = mock(KgfChannelMapper.class);
    private final ChatClient chatClient = mock(ChatClient.class);
    private final PromptTemplateService prompts = mock(PromptTemplateService.class);

    private KgfCourse course;
    private KgfKitService service;

    @BeforeAll
    static void registerTables() {
        MpTestSupport.initTables(KgfCourse.class, KgfLesson.class, KgfTrainingKit.class, KgfKitClaim.class, KgfChannel.class);
    }

    @BeforeEach
    void setUp() {
        course = new KgfCourse();
        course.setId(5L);
        course.setTitle("门店新员工操作规范");
        course.setSummary("入门微课。");
        course.setVersion(2);
        course.setStatus(KgfCourse.PUBLISHED);
        when(courseMapper.selectById(any(Serializable.class))).thenAnswer(inv -> course);
        when(lessonMapper.selectList(any())).thenReturn(List.of(lesson(1, "开店准备"), lesson(2, "清洁卫生")));
        when(prompts.render(eq("kit.guide"), anyMap())).thenReturn(new RenderedPrompt("kit.guide", 1, "提示词"));
        when(chatClient.chat(any(), any(ChatRequest.class))).thenReturn(new ChatResult(GUIDE, null, "stop", 10, 20, false));
        service = new KgfKitService(courseMapper, lessonMapper, kitMapper, claimMapper, channelMapper, chatClient, prompts);
    }

    private static KgfLesson lesson(int seq, String title) {
        KgfLesson lesson = new KgfLesson();
        lesson.setSeq(seq);
        lesson.setTitle(title);
        lesson.setKeyPointsJson("[{\"text\":\"要点甲" + seq + "\",\"anchors\":[\"P1\"]},{\"text\":\"要点乙" + seq + "\",\"anchors\":[\"P2\"]}]");
        lesson.setQuizJson("[{\"question\":\"问题" + seq + "\",\"options\":[\"甲\",\"乙\",\"丙\",\"丁\"],\"answer\":\"B\",\"anchors\":[\"P1\"]}]");
        return lesson;
    }

    @Test
    void generatesAKitWithLessonPlansExercisesAndTheAiTeacherGuide() {
        KitVo vo = service.generate(5L, false);

        ArgumentCaptor<KgfTrainingKit> saved = ArgumentCaptor.forClass(KgfTrainingKit.class);
        verify(kitMapper).insert(saved.capture());
        assertEquals(5L, saved.getValue().getCourseId());
        assertEquals(2, saved.getValue().getVersion(), "实训包版本 = 生成时的课程版本");
        JsonNode content = vo.content();
        assertEquals("门店新员工操作规范", content.path("courseTitle").asText());
        assertEquals(2, content.path("lessonPlans").size());
        assertEquals(4, content.path("lessonPlans").get(0).path("steps").size());
        assertEquals(4, content.path("exercises").size(), "每课一道测验加一项情景演练");
        assertEquals("帮助新员工掌握开店准备到闭店的基础流程。", content.path("teacherGuide").path("overview").asText());
        assertTrue(content.path("aiLabel").asText().contains("AI 生成"));
        assertEquals(2, vo.version());
        assertEquals(0, vo.claimCount());
        // 教师指南的提示词带课程标题、简介与大纲
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> vars = ArgumentCaptor.forClass(Map.class);
        verify(prompts).render(eq("kit.guide"), vars.capture());
        assertEquals("门店新员工操作规范", vars.getValue().get("title"));
        assertTrue(vars.getValue().get("outline").startsWith("第 1 课 开店准备：要点甲1；要点乙1\n第 2 课 清洁卫生："));
    }

    @Test
    void aKitForTheCurrentVersionIsReturnedWithoutCallingTheModelAgain() {
        KgfTrainingKit existing = new KgfTrainingKit();
        existing.setId(77L);
        existing.setCourseId(5L);
        existing.setVersion(2);
        existing.setContentJson("{\"courseTitle\":\"门店新员工操作规范\"}");
        when(kitMapper.selectOne(any())).thenReturn(existing);
        when(claimMapper.selectCount(any())).thenReturn(3L);

        KitVo vo = service.generate(5L, false);

        assertEquals(77L, vo.id());
        assertEquals(3, vo.claimCount());
        verifyNoInteractions(chatClient);
        verify(kitMapper, never()).insert(any(KgfTrainingKit.class));
    }

    @Test
    void regenerateReplacesTheContentAndKeepsTheSameKit() {
        KgfTrainingKit existing = new KgfTrainingKit();
        existing.setId(77L);
        existing.setCourseId(5L);
        existing.setVersion(2);
        existing.setContentJson("{}");
        when(kitMapper.selectOne(any())).thenReturn(existing);

        KitVo vo = service.generate(5L, true);

        assertEquals(77L, vo.id());
        assertTrue(vo.content().has("teacherGuide"));
        verify(kitMapper).update(any(), any());
        verify(kitMapper, never()).insert(any(KgfTrainingKit.class));
    }

    @Test
    void anUnusableGuideIsRetriedOnceThenReportedWithNothingSaved() {
        when(chatClient.chat(any(), any(ChatRequest.class))).thenReturn(new ChatResult("{\"overview\":\"只有概述\"}", null, "stop", 1, 1, false));

        ServiceException e = assertThrows(ServiceException.class, () -> service.generate(5L, false));

        assertEquals("教师指南缺少「教学建议」，请重试", e.getMessage());
        verify(chatClient, times(2)).chat(any(), any(ChatRequest.class));
        verify(kitMapper, never()).insert(any(KgfTrainingKit.class));
    }

    @Test
    void onlyPublishedCoursesGetAKit() {
        course.setStatus(KgfCourse.REVIEW);
        assertEquals("只有已发布的课程可以生成实训包", assertThrows(ServiceException.class, () -> service.generate(5L, false)).getMessage());
        course.setStatus(KgfCourse.OFFLINE);
        assertEquals("只有已发布的课程可以生成实训包", assertThrows(ServiceException.class, () -> service.generate(5L, false)).getMessage());
        course = null;
        assertEquals("课程不存在", assertThrows(ServiceException.class, () -> service.generate(5L, false)).getMessage());
        verifyNoInteractions(chatClient);
    }

    @Test
    void latestKitIsNullWhenTheCourseHasNone() {
        when(kitMapper.selectList(any())).thenReturn(List.of());
        assertNull(service.latestOf(5L));
    }

    // ---- 领取 ----

    private KgfTrainingKit kit() {
        KgfTrainingKit kit = new KgfTrainingKit();
        kit.setId(77L);
        kit.setCourseId(5L);
        kit.setVersion(2);
        when(kitMapper.selectById(any(Serializable.class))).thenReturn(kit);
        return kit;
    }

    private static KgfChannel channel(long id, String type, String name) {
        KgfChannel channel = new KgfChannel();
        channel.setId(id);
        channel.setChannelType(type);
        channel.setName(name);
        return channel;
    }

    @Test
    void anOutletClaimsTheKitAndTheClaimRecordsWhoDidIt() {
        kit();
        when(channelMapper.selectById(any(Serializable.class))).thenReturn(channel(22L, KgfChannel.OUTLET, "示例连锁·西安高新店"));

        ClaimVo vo = service.claim(77L, 22L, 1L);

        ArgumentCaptor<KgfKitClaim> saved = ArgumentCaptor.forClass(KgfKitClaim.class);
        verify(claimMapper).insert(saved.capture());
        assertEquals(77L, saved.getValue().getKitId());
        assertEquals(22L, saved.getValue().getOutletChannelId());
        assertEquals(1L, saved.getValue().getClaimedBy());
        assertEquals("示例连锁·西安高新店", vo.outletName());
        assertEquals(1L, vo.claimedBy());
    }

    @Test
    void aSecondClaimByTheSameOutletIsRefusedWithAReadableMessage() {
        kit();
        when(channelMapper.selectById(any(Serializable.class))).thenReturn(channel(22L, KgfChannel.OUTLET, "示例连锁·西安高新店"));
        when(claimMapper.insert(any(KgfKitClaim.class))).thenThrow(new DuplicateKeyException("uk_claim_kit_outlet"));
        assertEquals("该网点已领取过此实训包", assertThrows(ServiceException.class, () -> service.claim(77L, 22L, 1L)).getMessage());
    }

    @Test
    void onlyOutletChannelsCanClaimAndTheKitMustExist() {
        kit();
        when(channelMapper.selectById(any(Serializable.class))).thenReturn(channel(11L, KgfChannel.PROMOTER, "达人"));
        assertEquals("请选择有效的网点", assertThrows(ServiceException.class, () -> service.claim(77L, 11L, 1L)).getMessage());
        assertEquals("请选择有效的网点", assertThrows(ServiceException.class, () -> service.claim(77L, null, 1L)).getMessage());
        when(channelMapper.selectById(any(Serializable.class))).thenReturn(null);
        assertEquals("请选择有效的网点", assertThrows(ServiceException.class, () -> service.claim(77L, 99L, 1L)).getMessage());
        when(kitMapper.selectById(any(Serializable.class))).thenReturn(null);
        assertEquals("实训包不存在", assertThrows(ServiceException.class, () -> service.claim(1L, 22L, 1L)).getMessage());
        assertEquals("实训包不存在", assertThrows(ServiceException.class, () -> service.claims(1L)).getMessage());
        verify(claimMapper, never()).insert(any(KgfKitClaim.class));
    }

    @Test
    void theClaimListShowsOutletNames() {
        kit();
        KgfKitClaim claim = new KgfKitClaim();
        claim.setId(1L);
        claim.setKitId(77L);
        claim.setOutletChannelId(22L);
        claim.setClaimedBy(1L);
        when(claimMapper.selectList(any())).thenReturn(List.of(claim));
        when(channelMapper.selectBatchIds(any())).thenReturn(List.of(channel(22L, KgfChannel.OUTLET, "示例连锁·西安高新店")));

        List<ClaimVo> claims = service.claims(77L);

        assertEquals(1, claims.size());
        assertEquals("示例连锁·西安高新店", claims.get(0).outletName());
    }
}
