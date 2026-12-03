package org.dromara.kgf.biz.domain.bo;

import lombok.Data;

/** 生成分发链接：同一课程同一渠道只有一条链接；regenerate=true 时重新生成文案（追踪码不变，已分享的链接继续有效）。 */
@Data
public class DistLinkBo {

    private Long channelId;
    private boolean regenerate;
}
