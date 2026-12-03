package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.kgf.biz.config.KgfOrderProperties;
import org.dromara.kgf.biz.domain.KgfChannel;
import org.dromara.kgf.biz.domain.KgfClickEvent;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfDistLink;
import org.dromara.kgf.biz.domain.KgfOrder;
import org.dromara.kgf.biz.domain.KgfSettlement;
import org.dromara.kgf.biz.domain.vo.OrderVo;
import org.dromara.kgf.biz.domain.vo.PromoterOverviewVo;
import org.dromara.kgf.biz.domain.vo.SettlementVo;
import org.dromara.kgf.biz.mapper.KgfChannelMapper;
import org.dromara.kgf.biz.mapper.KgfClickEventMapper;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfDistLinkMapper;
import org.dromara.kgf.biz.mapper.KgfOrderMapper;
import org.dromara.kgf.biz.mapper.KgfSettlementMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 后台查询：订单列表、结算明细、CSV 导出，以及达人概览的统计。 */
@Tag("dev")
class OrderQueriesTest {

    private final KgfOrderMapper orderMapper = mock(KgfOrderMapper.class);
    private final KgfSettlementMapper settlementMapper = mock(KgfSettlementMapper.class);
    private final KgfChannelMapper channelMapper = mock(KgfChannelMapper.class);
    private final KgfDistLinkMapper linkMapper = mock(KgfDistLinkMapper.class);
    private final KgfClickEventMapper clickMapper = mock(KgfClickEventMapper.class);

    private KgfOrderService orders;
    private KgfPromoterService promoters;

    @BeforeAll
    static void init() {
        TenantTestSupport.withoutTenancy();
        MpTestSupport.initTables(KgfOrder.class, KgfSettlement.class, KgfChannel.class, KgfDistLink.class,
            KgfClickEvent.class, KgfCourse.class);
    }

    @BeforeEach
    void setUp() {
        orders = new KgfOrderService(mock(KgfCourseMapper.class), linkMapper, clickMapper, channelMapper, orderMapper,
            settlementMapper, mock(KgfSplitRuleService.class), mock(KgfLedgerService.class), new KgfOrderProperties(),
            mock(TransactionTemplate.class));
        promoters = new KgfPromoterService(channelMapper, linkMapper, clickMapper, orderMapper, settlementMapper);
    }

    private static KgfChannel channel(long id, String type, String name, String platform) {
        KgfChannel channel = new KgfChannel();
        channel.setId(id);
        channel.setChannelType(type);
        channel.setName(name);
        channel.setPlatform(platform);
        return channel;
    }

    private static KgfOrder order(long id, String no, String type, int amount, String buyer, Long promoter, Long outlet) {
        KgfOrder order = new KgfOrder();
        order.setId(id);
        order.setOrderNo(no);
        order.setOrderType(type);
        order.setCourseId(5L);
        order.setCourseTitle("示例课程");
        order.setBuyerName(buyer);
        order.setAmountFen(amount);
        order.setStatus("paid");
        order.setTrackCode(promoter == null ? null : "ABCD2345");
        order.setPromoterChannelId(promoter);
        order.setOutletChannelId(outlet);
        order.setCreateTime(new Date(1_759_478_400_000L));
        return order;
    }

    private static KgfSettlement part(long orderId, String type, String ref, int amount) {
        KgfSettlement s = new KgfSettlement();
        s.setOrderId(orderId);
        s.setPartyType(type);
        s.setPartyRef(ref);
        s.setAmountFen(amount);
        s.setRuleVersion(1);
        return s;
    }

    @Test
    void theOrderListCarriesChannelNamesAndTheTotal() {
        Page<KgfOrder> page = new Page<>(1, 10);
        page.setRecords(List.of(order(1, "KGF1", "course", 9900, "王先生", 11L, 22L), order(2, "KGF2", "course", 9900, "李女士", null, null)));
        page.setTotal(2);
        when(orderMapper.selectPage(any(), any())).thenReturn(page);
        when(channelMapper.selectBatchIds(any())).thenReturn(List.of(
            channel(11, "promoter", "小课达人阿梨", "douyin"), channel(22, "outlet", "示例连锁·西安高新店", null)));

        TableDataInfo<OrderVo> result = orders.list(null, null, new PageQuery(10, 1));

        assertEquals(2, result.getTotal());
        OrderVo first = result.getRows().get(0);
        assertEquals("KGF1", first.orderNo());
        assertEquals("小课达人阿梨", first.promoterName());
        assertEquals("示例连锁·西安高新店", first.outletName());
        assertEquals("", result.getRows().get(1).promoterName());
        assertEquals(9900, first.amountFen());
    }

    @Test
    void settlementsAreSortedCreatorPlatformOutletPromoterWithReadableNames() {
        when(orderMapper.selectById(any(Serializable.class))).thenReturn(order(1, "KGF1", "course", 9900, "王先生", 11L, 22L));
        when(channelMapper.selectBatchIds(any())).thenReturn(List.of(
            channel(11, "promoter", "小课达人阿梨", "douyin"), channel(22, "outlet", "示例连锁·西安高新店", null)));
        when(settlementMapper.selectList(any())).thenReturn(List.of(
            part(1, "promoter", "11", 1485), part(1, "creator", "1", 4950), part(1, "outlet", "22", 1485), part(1, "platform", "platform", 1980)));

        List<SettlementVo> rows = orders.settlements(1L);

        assertEquals(List.of("creator", "platform", "outlet", "promoter"), rows.stream().map(SettlementVo::partyType).toList());
        assertEquals(List.of("课程创作者", "课工坊平台", "示例连锁·西安高新店", "小课达人阿梨"), rows.stream().map(SettlementVo::partyName).toList());
        assertEquals(List.of(4950, 1980, 1485, 1485), rows.stream().map(SettlementVo::amountFen).toList());

        when(orderMapper.selectById(any(Serializable.class))).thenReturn(null);
        assertEquals("订单不存在", assertThrows(ServiceException.class, () -> orders.settlements(404L)).getMessage());
    }

    @Test
    void theCsvHasABomAHeaderOneRowPerPartyAndDefusesFormulasInBuyerNames() {
        when(orderMapper.selectList(any())).thenReturn(List.of(
            order(1, "KGF1", "course", 9900, "王先生", 11L, 22L),
            order(2, "KGF2", "org_license", 99_000, "=HYPERLINK(\"http://evil\")", null, null)));
        when(channelMapper.selectBatchIds(any())).thenReturn(List.of(
            channel(11, "promoter", "小课达人阿梨", "douyin"), channel(22, "outlet", "示例连锁·西安高新店", null)));
        when(settlementMapper.selectList(any())).thenReturn(List.of(
            part(1, "creator", "1", 4950), part(1, "platform", "platform", 1980), part(1, "outlet", "22", 1485), part(1, "promoter", "11", 1485),
            part(2, "creator", "1", 49_500), part(2, "platform", "platform", 49_500)));

        byte[] csv = orders.exportCsv(null);

        assertEquals((byte) 0xEF, csv[0]);
        assertEquals((byte) 0xBB, csv[1]);
        assertEquals((byte) 0xBF, csv[2]);
        String text = new String(csv, 3, csv.length - 3, StandardCharsets.UTF_8);
        String[] lines = text.split("\r\n");
        assertEquals("订单号,下单时间,订单类型,课程,买家/被授权方,订单金额(分),订单金额(元),追踪码,分润方,分润对象,分润金额(分),分润金额(元),规则版本", lines[0]);
        assertEquals(7, lines.length, "表头加 4 + 2 行");
        assertTrue(lines[1].startsWith("KGF1,"));
        assertTrue(lines[1].contains(",课程购买,示例课程,王先生,9900,99.00,ABCD2345,创作者,课程创作者,4950,49.50,1"));
        assertTrue(lines[4].contains(",达人,小课达人阿梨,1485,14.85,1"));
        assertTrue(lines[3].contains(",网点,示例连锁·西安高新店,1485,14.85,1"));
        // 公式被转成文本：单引号开头，且因含逗号 / 引号整格被引号包住
        assertTrue(lines[5].contains("\"'=HYPERLINK(\"\"http://evil\"\")\""), lines[5]);
        assertTrue(lines[5].contains(",机构授权,"));
    }

    @Test
    void anEmptyExportStillHasTheHeader() {
        when(orderMapper.selectList(any())).thenReturn(List.of());
        byte[] csv = orders.exportCsv("org_license");
        String text = new String(csv, 3, csv.length - 3, StandardCharsets.UTF_8);
        assertEquals(1, text.split("\r\n").length);
    }

    @Test
    void thePromoterOverviewAddsUpLinksClicksOrdersAndCommission() {
        KgfChannel ali = channel(11, "promoter", "小课达人阿梨", "douyin");
        KgfChannel lab = channel(12, "promoter", "职场成长研究所", "xiaohongshu");
        KgfDistLink linkA = new KgfDistLink();
        linkA.setChannelId(11L);
        linkA.setTrackCode("AAAAAAAA");
        KgfDistLink linkB = new KgfDistLink();
        linkB.setChannelId(12L);
        linkB.setTrackCode("BBBBBBBB");
        when(linkMapper.selectList(any())).thenReturn(List.of(linkA, linkB));
        when(clickMapper.selectMaps(any())).thenReturn(List.of(
            Map.of("track_code", "AAAAAAAA", "cnt", 5L), Map.of("track_code", "BBBBBBBB", "cnt", 2L)));
        when(orderMapper.selectList(any())).thenReturn(List.of(order(1, "KGF1", "course", 9900, "甲", 11L, null),
            order(2, "KGF2", "course", 9900, "乙", 11L, null), order(3, "KGF3", "course", 9900, "丙", 12L, null)));
        when(settlementMapper.selectList(any())).thenReturn(List.of(
            part(1, "promoter", "11", 1485), part(2, "promoter", "11", 1485), part(3, "promoter", "12", 1485)));

        PromoterOverviewVo all = promoters.stats(List.of(ali, lab), "all");

        assertEquals(2, all.links());
        assertEquals(7, all.clicks());
        assertEquals(3, all.orders());
        assertEquals(4455, all.commissionFen());
        assertEquals("all", all.scope());
        PromoterOverviewVo.ChannelStatVo first = all.channels().get(0);
        assertEquals("小课达人阿梨", first.name());
        assertEquals(1, first.links());
        assertEquals(5, first.clicks());
        assertEquals(2, first.orders());
        assertEquals(2970, first.commissionFen());
    }

    @Test
    void anOverviewWithoutAnyPromoterChannelIsAllZeros() {
        PromoterOverviewVo empty = promoters.stats(List.of(), "all");
        assertEquals(0, empty.links());
        assertEquals(0, empty.commissionFen());
        assertTrue(empty.channels().isEmpty());
    }
}
