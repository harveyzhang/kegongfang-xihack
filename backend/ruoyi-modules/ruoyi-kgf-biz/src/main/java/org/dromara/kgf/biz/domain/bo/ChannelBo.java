package org.dromara.kgf.biz.domain.bo;

import lombok.Data;

/** 新建渠道：channelType 为 promoter（达人）或 outlet（网点）；达人须带 platform（douyin / xiaohongshu / shipinhao / other）。 */
@Data
public class ChannelBo {

    private String channelType;
    private String name;
    private String platform;
    /** 绑定的登录账号（可选）：达人账号只看自己绑定的渠道。 */
    private Long bindUserId;
}
