package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.biz.config.KgfOrderProperties;
import org.dromara.kgf.biz.domain.KgfChannel;
import org.dromara.kgf.biz.domain.KgfClickEvent;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfDistLink;
import org.dromara.kgf.biz.domain.KgfLedgerEntry;
import org.dromara.kgf.biz.domain.KgfOrder;
import org.dromara.kgf.biz.domain.KgfSettlement;
import org.dromara.kgf.biz.domain.KgfSplitRule;
import org.dromara.kgf.biz.domain.bo.PlaceOrderBo;
import org.dromara.kgf.biz.domain.vo.LicenseVo;
import org.dromara.kgf.biz.domain.vo.OrderResultVo;
import org.dromara.kgf.biz.domain.vo.ShareVo;
import org.dromara.kgf.biz.mapper.KgfChannelMapper;
import org.dromara.kgf.biz.mapper.KgfClickEventMapper;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfDistLinkMapper;
import org.dromara.kgf.biz.mapper.KgfOrderMapper;
import org.dromara.kgf.biz.mapper.KgfSettlementMapper;
import org.dromara.kgf.biz.support.LedgerCrypto;
import org.dromara.kgf.biz.support.LicenseContent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 公开下单：价格、归因、四方分账落库、授权类订单写存证、拒绝的情形。 */
@Tag("dev")
class OrderServiceTest {

    private static final long COURSE_ID = 2106283893991686146L;

    private final KgfCourseMapper courseMapper = mock(KgfCourseMapper.class);
    private final KgfDistLinkMapper linkMapper = mock(KgfDistLinkMapper.class);
    private final KgfClickEventMapper clickMapper = mock(KgfClickEventMapper.class);
    private final KgfChannelMapper channelMapper = mock(KgfChannelMapper.class);
    private final KgfOrderMapper orderMapper = mock(KgfOrderMapper.class);
    private final KgfSettlementMapper settlementMapper = mock(KgfSettlementMapper.class);
    private final KgfSplitRuleService splitRules = mock(KgfSplitRuleService.class);
    private final KgfLedgerService ledger = mock(KgfLedgerService.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);

    private final KgfOrderProperties properties = new KgfOrderProperties();
    private KgfCourse course;
    private KgfOrderService service;

    @BeforeAll
    static void registerTables() {
        TenantTestSupport.withoutTenancy();
        MpTestSupport.initTables(KgfCourse.class, KgfDistLink.class, KgfClickEvent.class, KgfChannel.class, KgfOrder.class,
            KgfSettlement.class, KgfSplitRule.class);
    }

    @BeforeEach
    void setUp() {
        course = new KgfCourse();
        course.setId(COURSE_ID);
        course.setTenantId("000000");
        course.setTitle("示例连锁企业新员工操作规范");
        course.setVersion(1);
        course.setPriceFen(9900);
        course.setStatus(KgfCourse.PUBLISHED);
        course.setCreateBy(1L);
        when(courseMapper.selectById(any(Serializable.class))).thenAnswer(inv -> course);

        KgfSplitRule rule = new KgfSplitRule();
        rule.setVersion(3);
        rule.setCreatorPct(50);
        rule.setPlatformPct(20);
        rule.setOutletPct(15);
        rule.setPromoterPct(15);
        when(splitRules.active()).thenReturn(rule);

        KgfLedgerEntry entry = new KgfLedgerEntry();
        entry.setId(777L);
        when(ledger.append(anyString(), anyLong(), anyString())).thenReturn(entry);

        doAnswer(inv -> {
            Consumer<TransactionStatus> action = inv.getArgument(0);
            action.accept(mock(TransactionStatus.class));
            return null;
        }).when(tx).executeWithoutResult(any());

        service = new KgfOrderService(courseMapper, linkMapper, clickMapper, channelMapper, orderMapper, settlementMapper,
            splitRules, ledger, properties, tx);
    }

    private static KgfChannel channel(long id, String type, String name) {
        KgfChannel channel = new KgfChannel();
        channel.setId(id);
        channel.setChannelType(type);
        channel.setName(name);
        return channel;
    }

    private static KgfDistLink link(long courseId, long channelId, String code) {
        KgfDistLink link = new KgfDistLink();
        link.setCourseId(courseId);
        link.setChannelId(channelId);
        link.setTrackCode(code);
        return link;
    }

    private static PlaceOrderBo bo(String orderType) {
        PlaceOrderBo bo = new PlaceOrderBo();
        bo.setCourseId(COURSE_ID);
        bo.setOrderType(orderType);
        bo.setSessionId("session-1");
        bo.setBuyerName("王先生");
        return bo;
    }

    private KgfOrder savedOrder() {
        ArgumentCaptor<KgfOrder> captor = ArgumentCaptor.forClass(KgfOrder.class);
        verify(orderMapper).insert(captor.capture());
        return captor.getValue();
    }

    private List<KgfSettlement> savedSettlements() {
        ArgumentCaptor<KgfSettlement> captor = ArgumentCaptor.forClass(KgfSettlement.class);
        verify(settlementMapper, org.mockito.Mockito.atLeast(1)).insert(captor.capture());
        return new ArrayList<>(captor.getAllValues());
    }

    private static int share(OrderResultVo result, String party) {
        return result.settlements().stream().filter(s -> s.partyType().equals(party)).mapToInt(ShareVo::amountFen).sum();
    }

    @Test
    void aCourseOrderWithTrackCodeAndOutletIsSplitFourWaysAndPersisted() {
        when(linkMapper.selectOne(any())).thenReturn(link(COURSE_ID, 11L, "ABCD2345"));
        when(channelMapper.selectById(11L)).thenReturn(channel(11L, KgfChannel.PROMOTER, "小课达人阿梨"));
        when(channelMapper.selectOne(any())).thenReturn(channel(22L, KgfChannel.OUTLET, "示例连锁·西安高新店"));
        PlaceOrderBo bo = bo("course");
        bo.setTrackCode("abcd2345");
        bo.setOutletCode("xagx0001");

        OrderResultVo result = service.placeOrder(bo);

        assertEquals(9900, result.amountFen());
        assertEquals(4950, share(result, "creator"));
        assertEquals(1980, share(result, "platform"));
        assertEquals(1485, share(result, "outlet"));
        assertEquals(1485, share(result, "promoter"));
        assertEquals(List.of("creator", "platform", "outlet", "promoter"),
            result.settlements().stream().map(ShareVo::partyType).toList());
        assertNull(result.licenseUrl());
        assertTrue(result.orderNo().startsWith("KGF"));

        KgfOrder order = savedOrder();
        assertEquals(result.orderNo(), order.getOrderNo());
        assertEquals("course", order.getOrderType());
        assertEquals("ABCD2345", order.getTrackCode());
        assertEquals(11L, order.getPromoterChannelId());
        assertEquals(22L, order.getOutletChannelId());
        assertEquals("王先生", order.getBuyerName());
        assertEquals("paid", order.getStatus());
        assertEquals(9900, order.getAmountFen());
        assertEquals("示例连锁企业新员工操作规范", order.getCourseTitle());
        assertNull(order.getLedgerEntryId());
        assertNull(order.getLicenseJson());

        List<KgfSettlement> rows = savedSettlements();
        assertEquals(4, rows.size());
        assertTrue(rows.stream().allMatch(r -> r.getOrderId().equals(order.getId()) && r.getRuleVersion() == 3));
        assertEquals("1", rows.stream().filter(r -> r.getPartyType().equals("creator")).findFirst().orElseThrow().getPartyRef());
        assertEquals("platform", rows.stream().filter(r -> r.getPartyType().equals("platform")).findFirst().orElseThrow().getPartyRef());
        assertEquals("22", rows.stream().filter(r -> r.getPartyType().equals("outlet")).findFirst().orElseThrow().getPartyRef());
        assertEquals("11", rows.stream().filter(r -> r.getPartyType().equals("promoter")).findFirst().orElseThrow().getPartyRef());
        verifyNoInteractions(ledger);
    }

    @Test
    void anOrderWithoutAttributionGivesOnlyCreatorAndPlatformRows() {
        OrderResultVo result = service.placeOrder(bo("course"));

        assertEquals(List.of("creator", "platform"), result.settlements().stream().map(ShareVo::partyType).toList());
        assertEquals(4950, share(result, "creator"));
        assertEquals(4950, share(result, "platform"));
        assertEquals(2, savedSettlements().size());
        KgfOrder order = savedOrder();
        assertNull(order.getTrackCode());
        assertNull(order.getPromoterChannelId());
        assertNull(order.getOutletChannelId());
    }

    @Test
    void aTrackCodeOfAnotherCourseIsIgnoredAndTheSessionsLastClickForThisCourseIsUsedInstead() {
        when(linkMapper.selectOne(any())).thenReturn(link(999L, 11L, "OTHERCRS"));
        KgfClickEvent newest = new KgfClickEvent();
        newest.setTrackCode("OTHERCRS");
        KgfClickEvent older = new KgfClickEvent();
        older.setTrackCode("MINE2345");
        when(clickMapper.selectList(any())).thenReturn(List.of(newest, older));
        when(linkMapper.selectList(any())).thenReturn(List.of(link(COURSE_ID, 12L, "MINE2345")));
        when(channelMapper.selectById(12L)).thenReturn(channel(12L, KgfChannel.PROMOTER, "职场成长研究所"));
        PlaceOrderBo bo = bo("course");
        bo.setTrackCode("OTHERCRS");

        OrderResultVo result = service.placeOrder(bo);

        assertEquals(1485, share(result, "promoter"));
        assertEquals("MINE2345", savedOrder().getTrackCode());
        assertEquals(12L, savedOrder().getPromoterChannelId());
    }

    @Test
    void aSessionWithNoClicksForThisCourseGetsNoPromoter() {
        KgfClickEvent click = new KgfClickEvent();
        click.setTrackCode("OTHERCRS");
        when(clickMapper.selectList(any())).thenReturn(List.of(click));
        when(linkMapper.selectList(any())).thenReturn(List.of());

        OrderResultVo result = service.placeOrder(bo("course"));

        assertEquals(0, share(result, "promoter"));
        assertTrue(result.settlements().stream().noneMatch(s -> s.partyType().equals("promoter")));
    }

    @Test
    void anOutletChannelThatIsNotAnOutletOrAnUnknownCodeIsIgnored() {
        when(channelMapper.selectOne(any())).thenReturn(null);
        PlaceOrderBo bo = bo("course");
        bo.setOutletCode("NOPE0000");
        OrderResultVo result = service.placeOrder(bo);
        assertTrue(result.settlements().stream().noneMatch(s -> s.partyType().equals("outlet")));
        assertEquals(4950, share(result, "platform"));
    }

    @Test
    void anOrgLicenseOrderCostsTenTimesAndWritesALicenseLedgerEntry() {
        when(linkMapper.selectOne(any())).thenReturn(link(COURSE_ID, 11L, "ABCD2345"));
        when(channelMapper.selectById(11L)).thenReturn(channel(11L, KgfChannel.PROMOTER, "小课达人阿梨"));
        PlaceOrderBo bo = bo("org_license");
        bo.setTrackCode("ABCD2345");
        bo.setBuyerName("示例培训机构");

        OrderResultVo result = service.placeOrder(bo);

        assertEquals(99_000, result.amountFen());
        assertEquals(49_500, share(result, "creator"));
        assertEquals(14_850, share(result, "promoter"));
        assertEquals(34_650, share(result, "platform"), "没有网点：网点份额并入平台");
        assertEquals("/p/license/" + result.orderNo(), result.licenseUrl());

        KgfOrder order = savedOrder();
        assertEquals(777L, order.getLedgerEntryId());
        ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
        verify(ledger).append(eq("license"), eq(order.getId()), hash.capture());
        assertEquals(LedgerCrypto.sha256Hex(order.getLicenseJson()), hash.getValue());
        // 授权原文与订单字段一致，且包含授权范围
        assertTrue(LicenseContent.matches(order.getLicenseJson(), order.getOrderNo(), "org_license", COURSE_ID, "示例培训机构", 99_000));
        assertTrue(order.getLicenseJson().contains(LicenseContent.ORG_SCOPE));
        assertFalse(LicenseContent.matches(order.getLicenseJson(), order.getOrderNo(), "org_license", COURSE_ID, "别的机构", 99_000));
    }

    @Test
    void aCommercialLicenseCostsThirtyTimes() {
        OrderResultVo result = service.placeOrder(bo("commercial_license"));
        assertEquals(297_000, result.amountFen());
        assertTrue(savedOrder().getLicenseJson().contains(LicenseContent.COMMERCIAL_SCOPE));
        verify(ledger).append(eq("license"), anyLong(), anyString());
    }

    @Test
    void theMultipliersComeFromConfiguration() {
        properties.setOrgLicenseMultiplier(12);
        assertEquals(118_800, service.placeOrder(bo("org_license")).amountFen());
    }

    @Test
    void ifTheLedgerCannotBeWrittenNoOrderIsSaved() {
        when(ledger.append(anyString(), anyLong(), anyString())).thenThrow(new IllegalStateException("存证私钥不可用"));
        assertThrows(IllegalStateException.class, () -> service.placeOrder(bo("org_license")));
        verifyNoInteractions(orderMapper, settlementMapper);
    }

    @Test
    void anOfflineCourseCannotBeBought() {
        course.setStatus(KgfCourse.OFFLINE);
        ServiceException e = assertThrows(ServiceException.class, () -> service.placeOrder(bo("course")));
        assertEquals("课程已下架，暂不能购买", e.getMessage());
        verifyNoInteractions(orderMapper, settlementMapper, ledger);
    }

    @Test
    void unpublishedOrMissingCoursesCannotBeBought() {
        course.setStatus(KgfCourse.REVIEW);
        assertEquals("课程不存在或尚未发布", assertThrows(ServiceException.class, () -> service.placeOrder(bo("course"))).getMessage());
        course = null;
        assertEquals("课程不存在或尚未发布", assertThrows(ServiceException.class, () -> service.placeOrder(bo("course"))).getMessage());
        PlaceOrderBo noCourse = bo("course");
        noCourse.setCourseId(null);
        assertEquals("缺少课程 courseId", assertThrows(ServiceException.class, () -> service.placeOrder(noCourse)).getMessage());
        verifyNoInteractions(orderMapper, settlementMapper, ledger);
    }

    @Test
    void invalidInputsAreRejectedBeforeAnythingIsWritten() {
        assertEquals("订单类型不正确，只能是 course、org_license 或 commercial_license",
            assertThrows(ServiceException.class, () -> service.placeOrder(bo("free"))).getMessage());
        PlaceOrderBo noBuyer = bo("course");
        noBuyer.setBuyerName("  \t ");
        assertEquals("请填写购买人", assertThrows(ServiceException.class, () -> service.placeOrder(noBuyer)).getMessage());
        PlaceOrderBo noLicensee = bo("org_license");
        noLicensee.setBuyerName(null);
        assertEquals("请填写被授权方名称", assertThrows(ServiceException.class, () -> service.placeOrder(noLicensee)).getMessage());
        assertThrows(ServiceException.class, () -> service.placeOrder(null));
        verifyNoInteractions(orderMapper, settlementMapper, ledger);
    }

    @Test
    void aPriceThatOverflowsAfterTheMultiplierIsRejected() {
        course.setPriceFen(Integer.MAX_VALUE);
        ServiceException e = assertThrows(ServiceException.class, () -> service.placeOrder(bo("commercial_license")));
        assertEquals("订单金额超出范围", e.getMessage());
        verifyNoInteractions(orderMapper, ledger);
    }

    @Test
    void buyerNamesAreCleanedOfControlCharactersAndLimitedInLength() {
        assertEquals("王 先生", KgfOrderService.cleanName("  王\n\t先生  "));
        assertEquals("", KgfOrderService.cleanName(null));
        assertEquals(60, KgfOrderService.cleanName("甲".repeat(100)).length());
        assertEquals("=HYPERLINK(1)", KgfOrderService.cleanName("=HYPERLINK(1)"));
    }

    @Test
    void theLicenseCertificateIsBuiltFromTheStoredSnapshotAndOnlyForLicenseOrders() {
        String json = LicenseContent.json("KGF20261003162507AB12", "org_license", COURSE_ID, "示例课程", 1, "示例培训机构",
            LicenseContent.ORG_SCOPE, 99_000, 1_759_478_400_123L);
        KgfOrder order = new KgfOrder();
        order.setOrderNo("KGF20261003162507AB12");
        order.setOrderType("org_license");
        order.setLicenseJson(json);
        order.setLedgerEntryId(4242L);
        when(orderMapper.selectOne(any())).thenReturn(order);

        LicenseVo vo = service.license("KGF20261003162507AB12");

        assertEquals("示例课程", vo.courseTitle());
        assertEquals("示例培训机构", vo.licensee());
        assertEquals(LicenseContent.ORG_SCOPE, vo.scope());
        assertEquals("2025-10-03 16:00:00", vo.issuedAt(), "按 Asia/Shanghai 显示");
        assertEquals(4242L, vo.ledgerEntryId());
        assertEquals("/p/verify/4242", vo.verifyUrl());

        order.setOrderType("course");
        order.setLicenseJson(null);
        assertEquals("授权证书不存在", assertThrows(ServiceException.class, () -> service.license("KGF20261003162507AB12")).getMessage());
        when(orderMapper.selectOne(any())).thenReturn(null);
        assertEquals("授权证书不存在", assertThrows(ServiceException.class, () -> service.license("NOPE")).getMessage());
        assertEquals("授权证书不存在", assertThrows(ServiceException.class, () -> service.license(" ")).getMessage());
        verify(ledger, never()).append(anyString(), anyLong(), anyString());
    }
}
