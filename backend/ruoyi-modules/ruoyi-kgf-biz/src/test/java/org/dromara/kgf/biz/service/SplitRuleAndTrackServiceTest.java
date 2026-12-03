package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.biz.config.KgfOrderProperties;
import org.dromara.kgf.biz.domain.KgfClickEvent;
import org.dromara.kgf.biz.domain.KgfDistLink;
import org.dromara.kgf.biz.domain.KgfSplitRule;
import org.dromara.kgf.biz.domain.bo.SplitRuleBo;
import org.dromara.kgf.biz.domain.vo.TrackResultVo;
import org.dromara.kgf.biz.domain.vo.VersionVo;
import org.dromara.kgf.biz.mapper.KgfClickEventMapper;
import org.dromara.kgf.biz.mapper.KgfDistLinkMapper;
import org.dromara.kgf.biz.mapper.KgfSplitRuleMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 分润规则的保存与默认值，点击追踪的去重与哈希。 */
@Tag("dev")
class SplitRuleAndTrackServiceTest {

    @BeforeAll
    static void init() {
        TenantTestSupport.withoutTenancy();
        MpTestSupport.initTables(KgfSplitRule.class, KgfDistLink.class, KgfClickEvent.class);
    }

    // ---- 分润规则 ----

    private final KgfSplitRuleMapper ruleMapper = mock(KgfSplitRuleMapper.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);

    private KgfSplitRuleService rules() {
        doAnswer(inv -> {
            Consumer<TransactionStatus> action = inv.getArgument(0);
            action.accept(mock(TransactionStatus.class));
            return null;
        }).when(tx).executeWithoutResult(any());
        return new KgfSplitRuleService(ruleMapper, tx);
    }

    private static SplitRuleBo bo(int creator, int platform, int outlet, int promoter) {
        SplitRuleBo bo = new SplitRuleBo();
        bo.setCreatorPct(creator);
        bo.setPlatformPct(platform);
        bo.setOutletPct(outlet);
        bo.setPromoterPct(promoter);
        return bo;
    }

    @Test
    void savingARuleCreatesTheNextVersionAndDeactivatesTheOldOne() {
        when(ruleMapper.selectObjs(any())).thenReturn(List.of(3L));

        VersionVo version = rules().update(bo(40, 30, 15, 15));

        assertEquals(4, version.version());
        InOrder order = inOrder(ruleMapper);
        order.verify(ruleMapper).update(any(), any());
        ArgumentCaptor<KgfSplitRule> saved = ArgumentCaptor.forClass(KgfSplitRule.class);
        order.verify(ruleMapper).insert(saved.capture());
        assertEquals(4, saved.getValue().getVersion());
        assertEquals(40, saved.getValue().getCreatorPct());
        assertEquals(30, saved.getValue().getPlatformPct());
        assertEquals("1", saved.getValue().getActive());
    }

    @Test
    void aRuleThatDoesNotAddUpToOneHundredIsRejectedAndNothingIsWritten() {
        ServiceException e = assertThrows(ServiceException.class, () -> rules().update(bo(50, 20, 15, 14)));
        assertEquals("四项份额合计必须为 100（当前为 99）", e.getMessage());
        assertEquals("四项份额合计必须为 100（当前为 101）",
            assertThrows(ServiceException.class, () -> rules().update(bo(50, 20, 15, 16))).getMessage());
        assertEquals("每一项份额必须在 0 到 100 之间",
            assertThrows(ServiceException.class, () -> rules().update(bo(-10, 60, 25, 25))).getMessage());
        verify(ruleMapper, never()).insert(any(KgfSplitRule.class));
        verify(ruleMapper, never()).update(any(), any());
    }

    @Test
    void missingFieldsAreReported() {
        assertTrue(assertThrows(ServiceException.class, () -> rules().update(new SplitRuleBo())).getMessage().contains("四项份额"));
        assertTrue(assertThrows(ServiceException.class, () -> rules().update(null)).getMessage().contains("四项份额"));
    }

    @Test
    void aConcurrentSaveThatLosesTheVersionRaceGetsAReadableError() {
        when(ruleMapper.selectObjs(any())).thenReturn(List.of(1));
        when(ruleMapper.insert(any(KgfSplitRule.class))).thenThrow(new DuplicateKeyException("uk_rule_tenant_version"));
        assertEquals("规则刚被其他人更新，请刷新后重试",
            assertThrows(ServiceException.class, () -> rules().update(bo(50, 20, 15, 15))).getMessage());
    }

    @Test
    void theActiveRuleIsReadAndADefaultV1IsCreatedLazilyWhenTheTenantHasNone() {
        KgfSplitRule existing = new KgfSplitRule();
        existing.setVersion(2);
        when(ruleMapper.selectList(any())).thenReturn(List.of(existing));
        assertEquals(2, rules().active().getVersion());
        verify(ruleMapper, never()).insert(any(KgfSplitRule.class));

        when(ruleMapper.selectList(any())).thenReturn(List.of());
        KgfSplitRule created = rules().active();
        assertEquals(1, created.getVersion());
        assertEquals(50, created.getCreatorPct());
        assertEquals(20, created.getPlatformPct());
        assertEquals(15, created.getOutletPct());
        assertEquals(15, created.getPromoterPct());
        assertEquals("1", created.getActive());
        verify(ruleMapper).insert(any(KgfSplitRule.class));
    }

    @Test
    void ifTheDefaultWasCreatedByAConcurrentRequestItIsReadBack() {
        KgfSplitRule other = new KgfSplitRule();
        other.setVersion(1);
        when(ruleMapper.selectList(any())).thenReturn(List.of(), List.of(other));
        when(ruleMapper.insert(any(KgfSplitRule.class))).thenThrow(new DuplicateKeyException("dup"));
        assertEquals(1, rules().active().getVersion());
    }

    // ---- 点击追踪 ----

    private final KgfDistLinkMapper linkMapper = mock(KgfDistLinkMapper.class);
    private final KgfClickEventMapper clickMapper = mock(KgfClickEventMapper.class);
    private final KgfOrderProperties properties = new KgfOrderProperties();

    private KgfTrackService tracker() {
        KgfDistLink link = new KgfDistLink();
        link.setTrackCode("ABCD2345");
        link.setTenantId("000000");
        when(linkMapper.selectOne(any())).thenReturn(link);
        return new KgfTrackService(linkMapper, clickMapper, properties);
    }

    @Test
    void aFirstClickIsCountedWithHashedIpAndUserAgent() {
        TrackResultVo result = tracker().track("abcd2345", "session-1", "203.0.113.7", "Mozilla/5.0 (iPhone)");

        assertTrue(result.counted());
        ArgumentCaptor<KgfClickEvent> saved = ArgumentCaptor.forClass(KgfClickEvent.class);
        verify(clickMapper).insert(saved.capture());
        KgfClickEvent event = saved.getValue();
        assertEquals("ABCD2345", event.getTrackCode());
        assertEquals("session-1", event.getSessionId());
        assertEquals(64, event.getIpHash().length());
        assertEquals(64, event.getUaHash().length());
        assertFalse(event.getIpHash().contains("203.0.113.7"));
        assertNotEquals(event.getIpHash(), event.getUaHash());
    }

    @Test
    void theSameSessionAndCodeAreOnlyCountedOnce() {
        when(clickMapper.selectCount(any())).thenReturn(1L);
        assertFalse(tracker().track("ABCD2345", "session-1", "1.1.1.1", "ua").counted());
        verify(clickMapper, never()).insert(any(KgfClickEvent.class));
    }

    @Test
    void aRaceOnTheUniqueIndexIsNotCountedTwiceEither() {
        when(clickMapper.insert(any(KgfClickEvent.class))).thenThrow(new DuplicateKeyException("uk_click_session_track"));
        assertFalse(tracker().track("ABCD2345", "session-1", "1.1.1.1", "ua").counted());
    }

    @Test
    void unknownBlankOrOversizedInputsAreNotCountedAndNeverThrow() {
        when(linkMapper.selectOne(any())).thenReturn(null);
        KgfTrackService service = new KgfTrackService(linkMapper, clickMapper, properties);
        assertFalse(service.track("NOSUCH12", "session-1", "ip", "ua").counted());
        assertFalse(service.track("", "session-1", "ip", "ua").counted());
        assertFalse(service.track(null, "session-1", "ip", "ua").counted());
        assertFalse(service.track("ABCD2345", " ", "ip", "ua").counted());
        assertFalse(service.track("ABCD2345", "s".repeat(65), "ip", "ua").counted());
        verify(clickMapper, never()).insert(any(KgfClickEvent.class));
    }

    @Test
    void theHashIsSaltedStableAndEmptyForMissingValues() {
        KgfTrackService service = new KgfTrackService(linkMapper, clickMapper, properties);
        String once = service.hash("203.0.113.7");
        assertEquals(once, service.hash("203.0.113.7"));
        properties.setTrackSalt("another-salt");
        assertNotEquals(once, service.hash("203.0.113.7"), "盐不同，哈希不同");
        assertNull(service.hash(null));
        assertNull(service.hash(" "));
    }
}
