package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

/** 分发渠道：达人（promoter）与网点（outlet）。code 全局唯一；网点码用于下单归因。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_channel")
public class KgfChannel extends TenantEntity {

    public static final String PROMOTER = "promoter";
    public static final String OUTLET = "outlet";

    @TableId(value = "id")
    private Long id;
    private String channelType;
    private String name;
    /** 达人所在平台 douyin / xiaohongshu / shipinhao / other；网点为空。 */
    private String platform;
    /** 绑定的登录账号：达人账号只看自己绑定的渠道。 */
    private Long bindUserId;
    private String code;
}
