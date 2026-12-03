package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.tenant.helper.TenantHelper;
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
import org.dromara.kgf.biz.domain.vo.OrderVo;
import org.dromara.kgf.biz.domain.vo.SettlementVo;
import org.dromara.kgf.biz.domain.vo.ShareVo;
import org.dromara.kgf.biz.mapper.KgfChannelMapper;
import org.dromara.kgf.biz.mapper.KgfClickEventMapper;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfDistLinkMapper;
import org.dromara.kgf.biz.mapper.KgfOrderMapper;
import org.dromara.kgf.biz.mapper.KgfSettlementMapper;
import org.dromara.kgf.biz.support.Codes;
import org.dromara.kgf.biz.support.CourseJson;
import org.dromara.kgf.biz.support.CsvWriter;
import org.dromara.kgf.biz.support.LedgerCrypto;
import org.dromara.kgf.biz.support.LicenseContent;
import org.dromara.kgf.biz.support.Money;
import org.dromara.kgf.biz.support.SettlementCalculator;
import org.dromara.kgf.biz.support.SettlementCalculator.Share;
import org.dromara.kgf.biz.support.Texts;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.stream.Collectors;

/**
 * 订单与结算：公开下单（模拟已付）、归因、四方分账、授权类订单写存证，以及后台的订单、结算明细与 CSV 导出。
 * 公开请求没有租户上下文：课程与链接的查找在 TenantHelper.ignore 里做，之后全部写入都用课程所属租户（TenantHelper.dynamic）。
 */
@Service
@RequiredArgsConstructor
public class KgfOrderService {

    static final String LICENSE_OBJECT_TYPE = "license";
    static final Set<String> ORDER_TYPES = Set.of(KgfOrder.COURSE, KgfOrder.ORG_LICENSE, KgfOrder.COMMERCIAL_LICENSE);
    private static final int MAX_BUYER_NAME = 60;
    private static final int MAX_SESSION = 64;
    private static final int EXPORT_LIMIT = 50_000;
    private static final int IN_CHUNK = 1000;
    private static final List<String> PARTY_ORDER = List.of(SettlementCalculator.CREATOR, SettlementCalculator.PLATFORM,
        SettlementCalculator.OUTLET, SettlementCalculator.PROMOTER);

    private final KgfCourseMapper courseMapper;
    private final KgfDistLinkMapper linkMapper;
    private final KgfClickEventMapper clickMapper;
    private final KgfChannelMapper channelMapper;
    private final KgfOrderMapper orderMapper;
    private final KgfSettlementMapper settlementMapper;
    private final KgfSplitRuleService splitRules;
    private final KgfLedgerService ledger;
    private final KgfOrderProperties properties;
    private final TransactionTemplate tx;

    // ---- 公开下单 ----

    public OrderResultVo placeOrder(PlaceOrderBo bo) {
        if (bo == null) {
            throw new ServiceException("缺少下单信息");
        }
        String orderType = bo.getOrderType() == null ? "" : bo.getOrderType().strip();
        if (!ORDER_TYPES.contains(orderType)) {
            throw new ServiceException("订单类型不正确，只能是 course、org_license 或 commercial_license");
        }
        String buyer = cleanName(bo.getBuyerName());
        if (buyer.isEmpty()) {
            throw new ServiceException(KgfOrder.COURSE.equals(orderType) ? "请填写购买人" : "请填写被授权方名称");
        }
        String session = bo.getSessionId() == null ? null : Texts.truncate(bo.getSessionId().strip(), MAX_SESSION);
        KgfCourse course = publishedCourseForOrder(bo.getCourseId());
        return TenantHelper.dynamic(course.getTenantId(),
            () -> place(course, orderType, buyer, session, bo.getTrackCode(), bo.getOutletCode()));
    }

    private OrderResultVo place(KgfCourse course, String orderType, String buyer, String session, String trackCode,
                                String outletCode) {
        KgfDistLink link = resolveLink(course, trackCode, session);
        KgfChannel promoter = link == null ? null : promoterOf(link);
        KgfChannel outlet = resolveOutlet(outletCode);
        KgfSplitRule rule = splitRules.active();
        int amountFen = priceFor(course, orderType);
        List<Share> shares = SettlementCalculator.split(amountFen, KgfSplitRuleService.toRule(rule), promoter != null, outlet != null);

        KgfOrder order = new KgfOrder();
        order.setId(IdWorker.getId());
        order.setOrderNo(Codes.orderNo(LocalDateTime.now()));
        order.setOrderType(orderType);
        order.setCourseId(course.getId());
        order.setCourseTitle(Texts.truncate(course.getTitle(), 200));
        order.setTrackCode(link == null ? null : link.getTrackCode());
        order.setPromoterChannelId(promoter == null ? null : promoter.getId());
        order.setOutletChannelId(outlet == null ? null : outlet.getId());
        order.setBuyerName(buyer);
        order.setSessionId(session);
        order.setAmountFen(amountFen);
        order.setStatus(KgfOrder.PAID);

        String licenseUrl = null;
        if (!KgfOrder.COURSE.equals(orderType)) {
            // 授权类订单：授权内容的规范化 JSON 的哈希写进存证链。先写存证（链上追加在 JVM 内串行、自己提交），
            // 再在一个短事务里写订单与结算；存证写成而订单没写成时，链上只多一条无人引用的条目（链只增不改）。
            String licenseJson = LicenseContent.json(order.getOrderNo(), orderType, course.getId(), course.getTitle(),
                course.getVersion() == null ? 0 : course.getVersion(), buyer, LicenseContent.scope(orderType), amountFen,
                System.currentTimeMillis());
            KgfLedgerEntry entry = ledger.append(LICENSE_OBJECT_TYPE, order.getId(), LedgerCrypto.sha256Hex(licenseJson));
            order.setLicenseJson(licenseJson);
            order.setLedgerEntryId(entry.getId());
            licenseUrl = "/p/license/" + order.getOrderNo();
        }

        List<KgfSettlement> rows = new ArrayList<>();
        for (Share share : shares) {
            KgfSettlement row = new KgfSettlement();
            row.setOrderId(order.getId());
            row.setPartyType(share.partyType());
            row.setPartyRef(partyRef(share.partyType(), course, promoter, outlet));
            row.setAmountFen((int) share.amountFen());
            row.setRuleVersion(rule.getVersion());
            rows.add(row);
        }
        tx.executeWithoutResult(status -> {
            orderMapper.insert(order);
            rows.forEach(settlementMapper::insert);
        });
        return new OrderResultVo(order.getOrderNo(), amountFen,
            shares.stream().map(s -> new ShareVo(s.partyType(), (int) s.amountFen())).toList(), licenseUrl);
    }

    /** 公开下单只认已发布的课程；下架的课程提示「课程已下架」。 */
    private KgfCourse publishedCourseForOrder(Long courseId) {
        if (courseId == null) {
            throw new ServiceException("缺少课程 courseId");
        }
        KgfCourse course = TenantHelper.ignore(() -> courseMapper.selectById(courseId));
        if (course == null || (!KgfCourse.PUBLISHED.equals(course.getStatus()) && !KgfCourse.OFFLINE.equals(course.getStatus()))) {
            throw new ServiceException("课程不存在或尚未发布");
        }
        if (KgfCourse.OFFLINE.equals(course.getStatus())) {
            throw new ServiceException("课程已下架，暂不能购买");
        }
        return course;
    }

    /** 订单金额（分）：课程价 × 倍数（课程 1、机构授权 10、商用授权 30，倍数在配置里）。 */
    int priceFor(KgfCourse course, String orderType) {
        int price = course.getPriceFen() == null ? KgfCourseService.DEFAULT_PRICE_FEN : course.getPriceFen();
        int multiplier = switch (orderType) {
            case KgfOrder.ORG_LICENSE -> properties.getOrgLicenseMultiplier();
            case KgfOrder.COMMERCIAL_LICENSE -> properties.getCommercialLicenseMultiplier();
            default -> 1;
        };
        try {
            return Math.toIntExact(Math.multiplyExact((long) price, (long) multiplier));
        } catch (ArithmeticException e) {
            throw new ServiceException("订单金额超出范围");
        }
    }

    /** 归因：优先用请求带的追踪码（须属于这门课）；否则取该会话内对这门课最后一次点击。 */
    private KgfDistLink resolveLink(KgfCourse course, String trackCode, String session) {
        String code = KgfTrackService.normalizeCode(trackCode);
        if (!code.isEmpty()) {
            KgfDistLink link = linkMapper.selectOne(new LambdaQueryWrapper<KgfDistLink>().eq(KgfDistLink::getTrackCode, code));
            if (link != null && course.getId().equals(link.getCourseId())) {
                return link;
            }
        }
        if (StringUtils.isBlank(session)) {
            return null;
        }
        List<KgfClickEvent> clicks = clickMapper.selectList(new LambdaQueryWrapper<KgfClickEvent>()
            .eq(KgfClickEvent::getSessionId, session)
            .orderByDesc(KgfClickEvent::getCreateTime).orderByDesc(KgfClickEvent::getId).last("limit 20"));
        if (clicks.isEmpty()) {
            return null;
        }
        Map<String, KgfDistLink> links = linkMapper.selectList(new LambdaQueryWrapper<KgfDistLink>()
                .eq(KgfDistLink::getCourseId, course.getId())
                .in(KgfDistLink::getTrackCode, clicks.stream().map(KgfClickEvent::getTrackCode).toList()))
            .stream().collect(Collectors.toMap(KgfDistLink::getTrackCode, l -> l));
        for (KgfClickEvent click : clicks) {
            KgfDistLink link = links.get(click.getTrackCode());
            if (link != null) {
                return link;
            }
        }
        return null;
    }

    private KgfChannel promoterOf(KgfDistLink link) {
        KgfChannel channel = channelMapper.selectById(link.getChannelId());
        return channel != null && KgfChannel.PROMOTER.equals(channel.getChannelType()) ? channel : null;
    }

    private KgfChannel resolveOutlet(String outletCode) {
        String code = KgfTrackService.normalizeCode(outletCode);
        if (code.isEmpty()) {
            return null;
        }
        return channelMapper.selectOne(new LambdaQueryWrapper<KgfChannel>()
            .eq(KgfChannel::getCode, code).eq(KgfChannel::getChannelType, KgfChannel.OUTLET));
    }

    private static String partyRef(String partyType, KgfCourse course, KgfChannel promoter, KgfChannel outlet) {
        return switch (partyType) {
            case SettlementCalculator.CREATOR -> course.getCreateBy() == null ? "creator" : String.valueOf(course.getCreateBy());
            case SettlementCalculator.OUTLET -> String.valueOf(outlet.getId());
            case SettlementCalculator.PROMOTER -> String.valueOf(promoter.getId());
            default -> "platform";
        };
    }

    /** 买家名称是不可信输入：去掉控制字符与首尾空白，限长。 */
    static String cleanName(String name) {
        if (name == null) {
            return "";
        }
        return Texts.truncate(name.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").strip(), MAX_BUYER_NAME);
    }

    // ---- 授权证书（公开） ----

    public LicenseVo license(String orderNo) {
        KgfOrder order = orderNo == null || orderNo.isBlank() ? null : TenantHelper.ignore(() -> orderMapper.selectOne(
            new LambdaQueryWrapper<KgfOrder>().eq(KgfOrder::getOrderNo, orderNo.strip())));
        if (order == null || KgfOrder.COURSE.equals(order.getOrderType()) || order.getLicenseJson() == null) {
            throw new ServiceException("授权证书不存在");
        }
        JsonNode license = CourseJson.readOrNull(order.getLicenseJson());
        if (license == null) {
            throw new ServiceException("授权证书不存在");
        }
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        format.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
        return new LicenseVo(order.getOrderNo(), order.getOrderType(), license.path("courseTitle").asText(""),
            license.path("licensee").asText(""), license.path("scope").asText(""),
            format.format(new Date(license.path("issuedAt").asLong())), order.getLedgerEntryId(),
            "/p/verify/" + order.getLedgerEntryId());
    }

    // ---- 后台：订单、结算、导出 ----

    public TableDataInfo<OrderVo> list(String orderType, Long courseId, PageQuery pageQuery) {
        Page<KgfOrder> page = orderMapper.selectPage(pageQuery.build(), new LambdaQueryWrapper<KgfOrder>()
            .eq(StringUtils.isNotBlank(orderType), KgfOrder::getOrderType, orderType)
            .eq(courseId != null, KgfOrder::getCourseId, courseId)
            .select(KgfOrder.class, field -> !"license_json".equals(field.getColumn()))
            .orderByDesc(KgfOrder::getCreateTime)
            .orderByDesc(KgfOrder::getId));
        Map<Long, KgfChannel> channels = channelsOf(page.getRecords());
        List<OrderVo> rows = page.getRecords().stream().map(o -> OrderVo.from(o,
            nameOf(channels, o.getPromoterChannelId()), nameOf(channels, o.getOutletChannelId()))).toList();
        return new TableDataInfo<>(rows, page.getTotal());
    }

    public List<SettlementVo> settlements(Long orderId) {
        KgfOrder order = orderId == null ? null : orderMapper.selectById(orderId);
        if (order == null) {
            throw new ServiceException("订单不存在");
        }
        Map<Long, KgfChannel> channels = channelsOf(List.of(order));
        return settlementMapper.selectList(new LambdaQueryWrapper<KgfSettlement>().eq(KgfSettlement::getOrderId, orderId))
            .stream()
            .sorted((a, b) -> Integer.compare(PARTY_ORDER.indexOf(a.getPartyType()), PARTY_ORDER.indexOf(b.getPartyType())))
            .map(s -> new SettlementVo(s.getPartyType(), s.getPartyRef(), partyName(s, channels), s.getAmountFen(),
                s.getRuleVersion()))
            .toList();
    }

    /** 结算 CSV（UTF-8 带 BOM）：每个订单每一方一行；orderType 为空导出全部。 */
    public byte[] exportCsv(String orderType) {
        List<KgfOrder> orders = orderMapper.selectList(new LambdaQueryWrapper<KgfOrder>()
            .select(KgfOrder.class, field -> !"license_json".equals(field.getColumn()))
            .eq(StringUtils.isNotBlank(orderType), KgfOrder::getOrderType, orderType)
            .orderByDesc(KgfOrder::getCreateTime).orderByDesc(KgfOrder::getId)
            .last("limit " + EXPORT_LIMIT));
        Map<Long, KgfChannel> channels = channelsOf(orders);
        Map<Long, List<KgfSettlement>> byOrder = new HashMap<>();
        List<Long> ids = orders.stream().map(KgfOrder::getId).toList();
        for (int from = 0; from < ids.size(); from += IN_CHUNK) {
            settlementMapper.selectList(new LambdaQueryWrapper<KgfSettlement>()
                    .in(KgfSettlement::getOrderId, ids.subList(from, Math.min(ids.size(), from + IN_CHUNK))))
                .forEach(s -> byOrder.computeIfAbsent(s.getOrderId(), k -> new ArrayList<>()).add(s));
        }

        SimpleDateFormat time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        List<List<String>> rows = new ArrayList<>();
        for (KgfOrder order : orders) {
            List<KgfSettlement> parts = byOrder.getOrDefault(order.getId(), List.of()).stream()
                .sorted((a, b) -> Integer.compare(PARTY_ORDER.indexOf(a.getPartyType()), PARTY_ORDER.indexOf(b.getPartyType())))
                .toList();
            for (KgfSettlement part : parts) {
                rows.add(List.of(order.getOrderNo(), order.getCreateTime() == null ? "" : time.format(order.getCreateTime()),
                    orderTypeLabel(order.getOrderType()), nz(order.getCourseTitle()), order.getBuyerName(),
                    String.valueOf(order.getAmountFen()), Money.yuan(order.getAmountFen()), nz(order.getTrackCode()),
                    partyLabel(part.getPartyType()), partyName(part, channels), String.valueOf(part.getAmountFen()),
                    Money.yuan(part.getAmountFen()), String.valueOf(part.getRuleVersion())));
            }
        }
        return CsvWriter.write(List.of("订单号", "下单时间", "订单类型", "课程", "买家/被授权方", "订单金额(分)", "订单金额(元)",
            "追踪码", "分润方", "分润对象", "分润金额(分)", "分润金额(元)", "规则版本"), rows);
    }

    private Map<Long, KgfChannel> channelsOf(List<KgfOrder> orders) {
        List<Long> ids = new ArrayList<>();
        orders.forEach(o -> {
            if (o.getPromoterChannelId() != null) {
                ids.add(o.getPromoterChannelId());
            }
            if (o.getOutletChannelId() != null) {
                ids.add(o.getOutletChannelId());
            }
        });
        Map<Long, KgfChannel> map = new HashMap<>();
        if (!ids.isEmpty()) {
            channelMapper.selectBatchIds(ids.stream().distinct().toList()).forEach(c -> map.put(c.getId(), c));
        }
        return map;
    }

    private static String nameOf(Map<Long, KgfChannel> channels, Long id) {
        KgfChannel channel = id == null ? null : channels.get(id);
        return channel == null ? "" : channel.getName();
    }

    private static String partyName(KgfSettlement s, Map<Long, KgfChannel> channels) {
        return switch (s.getPartyType()) {
            case SettlementCalculator.CREATOR -> "课程创作者";
            case SettlementCalculator.PLATFORM -> "课工坊平台";
            default -> {
                try {
                    yield nameOf(channels, Long.valueOf(s.getPartyRef()));
                } catch (NumberFormatException e) {
                    yield "";
                }
            }
        };
    }

    static String orderTypeLabel(String orderType) {
        return switch (orderType == null ? "" : orderType) {
            case KgfOrder.COURSE -> "课程购买";
            case KgfOrder.ORG_LICENSE -> "机构授权";
            case KgfOrder.COMMERCIAL_LICENSE -> "商用授权";
            default -> orderType == null ? "" : orderType.toLowerCase(Locale.ROOT);
        };
    }

    static String partyLabel(String partyType) {
        return switch (partyType) {
            case SettlementCalculator.CREATOR -> "创作者";
            case SettlementCalculator.PLATFORM -> "平台";
            case SettlementCalculator.OUTLET -> "网点";
            case SettlementCalculator.PROMOTER -> "达人";
            default -> partyType;
        };
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
