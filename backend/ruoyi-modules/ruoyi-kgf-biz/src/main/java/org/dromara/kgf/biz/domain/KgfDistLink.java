package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

/** 分发链接：每门课每个渠道一条；JSON 列在实体里是 JSON 文本。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_dist_link")
public class KgfDistLink extends TenantEntity {

    @TableId(value = "id")
    private Long id;
    private Long courseId;
    private Long channelId;
    /** 全局唯一 8 位追踪码。 */
    private String trackCode;
    /** 分平台文案 {douyin, xiaohongshu, shipinhao}。 */
    private String copyJson;
    /** 文案两道合规的结果。 */
    private String complianceJson;
}
