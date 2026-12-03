package org.dromara.kgf.biz.domain.vo;

import java.util.Date;

/** 网点领取记录；claimedBy 是操作人的用户 ID。 */
public record ClaimVo(Long id, Long kitId, Long outletChannelId, String outletName, Long claimedBy, Date createTime) {
}
