package org.dromara.kgf.biz.domain.vo;

/**
 * 工作台指标。aiCostYuan 是 JSON 数字（单位元，估算值，4 位小数）；revenueFen 是订单金额合计（整数分）；没有数据时各项为 0。
 */
public record StatOverviewVo(long courseCount, long publishedCount, long aiRunCount, double aiCostYuan, int langCount,
                             long orderCount, long revenueFen, long clickCount, long kitClaimCount) {
}
