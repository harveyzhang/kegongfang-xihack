package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

/** 点击事件：同一 session_id + track_code 只记一次；IP 与 UA 只存加盐哈希。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_click_event")
public class KgfClickEvent extends TenantEntity {

    @TableId(value = "id")
    private Long id;
    private String trackCode;
    private String sessionId;
    private String ipHash;
    private String uaHash;
}
