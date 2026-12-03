package org.dromara.kgf.biz.domain.vo;

import org.dromara.kgf.biz.domain.KgfChannel;

import java.util.Date;

/** 渠道列表项。 */
public record ChannelVo(Long id, String channelType, String name, String platform, Long bindUserId, String code,
                        Date createTime) {

    public static ChannelVo from(KgfChannel c) {
        return new ChannelVo(c.getId(), c.getChannelType(), c.getName(), c.getPlatform() == null ? "" : c.getPlatform(),
            c.getBindUserId(), c.getCode(), c.getCreateTime());
    }
}
