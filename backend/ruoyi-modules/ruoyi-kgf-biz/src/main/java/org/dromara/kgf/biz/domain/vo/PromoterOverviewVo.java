package org.dromara.kgf.biz.domain.vo;

import java.util.List;

/**
 * 达人概览。绑定了达人渠道的登录账号只看自己绑定的渠道（scope=bound），其余账号看全部达人渠道（scope=all）。
 * commissionFen 为达人份额合计（分）。
 */
public record PromoterOverviewVo(long links, long clicks, long orders, long commissionFen, String scope,
                                 List<ChannelStatVo> channels) {

    public record ChannelStatVo(Long channelId, String name, String platform, long links, long clicks, long orders,
                                long commissionFen) {
    }
}
