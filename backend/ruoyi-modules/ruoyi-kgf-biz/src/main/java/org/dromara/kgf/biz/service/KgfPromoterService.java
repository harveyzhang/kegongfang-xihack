package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import lombok.RequiredArgsConstructor;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.kgf.biz.domain.KgfChannel;
import org.dromara.kgf.biz.domain.KgfClickEvent;
import org.dromara.kgf.biz.domain.KgfDistLink;
import org.dromara.kgf.biz.domain.KgfOrder;
import org.dromara.kgf.biz.domain.KgfSettlement;
import org.dromara.kgf.biz.domain.vo.PromoterOverviewVo;
import org.dromara.kgf.biz.domain.vo.PromoterOverviewVo.ChannelStatVo;
import org.dromara.kgf.biz.mapper.KgfChannelMapper;
import org.dromara.kgf.biz.mapper.KgfClickEventMapper;
import org.dromara.kgf.biz.mapper.KgfDistLinkMapper;
import org.dromara.kgf.biz.mapper.KgfOrderMapper;
import org.dromara.kgf.biz.mapper.KgfSettlementMapper;
import org.dromara.kgf.biz.support.SettlementCalculator;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 达人概览：链接数、点击数、订单数与佣金合计（达人份额，分）。
 * 绑定了达人渠道的登录账号只看自己绑定的渠道（scope=bound）；没有绑定的账号（如租户管理员）看当前租户的全部达人渠道（scope=all）。
 */
@Service
@RequiredArgsConstructor
public class KgfPromoterService {

    static final String SCOPE_BOUND = "bound";
    static final String SCOPE_ALL = "all";

    private final KgfChannelMapper channelMapper;
    private final KgfDistLinkMapper linkMapper;
    private final KgfClickEventMapper clickMapper;
    private final KgfOrderMapper orderMapper;
    private final KgfSettlementMapper settlementMapper;

    public PromoterOverviewVo overview() {
        Long userId = LoginHelper.getUserId();
        List<KgfChannel> promoters = channelMapper.selectList(new LambdaQueryWrapper<KgfChannel>()
            .eq(KgfChannel::getChannelType, KgfChannel.PROMOTER).orderByAsc(KgfChannel::getCreateTime).orderByAsc(KgfChannel::getId));
        List<KgfChannel> bound = promoters.stream().filter(c -> userId != null && userId.equals(c.getBindUserId())).toList();
        List<KgfChannel> scope = bound.isEmpty() ? promoters : bound;
        return stats(scope, bound.isEmpty() ? SCOPE_ALL : SCOPE_BOUND);
    }

    PromoterOverviewVo stats(List<KgfChannel> channels, String scope) {
        if (channels.isEmpty()) {
            return new PromoterOverviewVo(0, 0, 0, 0, scope, List.of());
        }
        List<Long> ids = channels.stream().map(KgfChannel::getId).toList();
        List<KgfDistLink> links = linkMapper.selectList(new LambdaQueryWrapper<KgfDistLink>()
            .select(KgfDistLink::getChannelId, KgfDistLink::getTrackCode).in(KgfDistLink::getChannelId, ids));
        Map<Long, Long> linkCounts = links.stream().collect(Collectors.groupingBy(KgfDistLink::getChannelId, Collectors.counting()));
        Map<String, Long> channelByCode = new HashMap<>();
        links.forEach(l -> channelByCode.put(l.getTrackCode(), l.getChannelId()));

        Map<Long, Long> clickCounts = new HashMap<>();
        if (!channelByCode.isEmpty()) {
            clickMapper.selectMaps(new QueryWrapper<KgfClickEvent>().select("track_code, COUNT(*) AS cnt")
                    .in("track_code", channelByCode.keySet()).groupBy("track_code"))
                .forEach(row -> clickCounts.merge(channelByCode.get(String.valueOf(row.get("track_code"))),
                    ((Number) row.get("cnt")).longValue(), Long::sum));
        }

        List<KgfOrder> orders = orderMapper.selectList(new LambdaQueryWrapper<KgfOrder>()
            .select(KgfOrder::getId, KgfOrder::getPromoterChannelId).in(KgfOrder::getPromoterChannelId, ids));
        Map<Long, Long> orderCounts = orders.stream()
            .collect(Collectors.groupingBy(KgfOrder::getPromoterChannelId, Collectors.counting()));

        Map<Long, Long> commissions = new HashMap<>();
        settlementMapper.selectList(new LambdaQueryWrapper<KgfSettlement>()
                .eq(KgfSettlement::getPartyType, SettlementCalculator.PROMOTER)
                .in(KgfSettlement::getPartyRef, ids.stream().map(String::valueOf).toList()))
            .forEach(s -> commissions.merge(Long.valueOf(s.getPartyRef()), (long) s.getAmountFen(), Long::sum));

        List<ChannelStatVo> perChannel = new ArrayList<>();
        long totalLinks = 0;
        long totalClicks = 0;
        long totalOrders = 0;
        long totalCommission = 0;
        for (KgfChannel channel : channels) {
            long l = linkCounts.getOrDefault(channel.getId(), 0L);
            long c = clickCounts.getOrDefault(channel.getId(), 0L);
            long o = orderCounts.getOrDefault(channel.getId(), 0L);
            long m = commissions.getOrDefault(channel.getId(), 0L);
            perChannel.add(new ChannelStatVo(channel.getId(), channel.getName(),
                channel.getPlatform() == null ? "" : channel.getPlatform(), l, c, o, m));
            totalLinks += l;
            totalClicks += c;
            totalOrders += o;
            totalCommission += m;
        }
        return new PromoterOverviewVo(totalLinks, totalClicks, totalOrders, totalCommission, scope, perChannel);
    }
}
