package org.dromara.kgf.biz.domain.vo;

import java.math.BigDecimal;

/** 宣传片状态；不返回供应商下载地址或私有对象键。费用为配置价格估算，不代表实际账单。 */
public record PromotionVo(boolean enabled, String status, String attemptId, String taskId, String createdAt,
                          String errorMessage, Long mediaId, String contentUrl, int durationSeconds,
                          String resolution, BigDecimal estimatedCostYuan) { }
