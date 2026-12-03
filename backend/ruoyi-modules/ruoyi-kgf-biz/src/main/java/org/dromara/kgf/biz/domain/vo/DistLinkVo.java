package org.dromara.kgf.biz.domain.vo;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Date;

/**
 * 分发链接。url 是相对路径 /p/course/{id}?ref={trackCode}；compliance 是两道合规的结果（{available, blocked, issues[]}）。
 * clickCount / orderCount / commissionFen 在刚生成时为 0，列表里是实时汇总（commissionFen 为达人份额合计，分）。
 */
public record DistLinkVo(Long id, Long courseId, Long channelId, String channelName, String platform, String trackCode,
                         String url, CopyVo copy, JsonNode compliance, long clickCount, long orderCount,
                         long commissionFen, Date createTime) {
}
