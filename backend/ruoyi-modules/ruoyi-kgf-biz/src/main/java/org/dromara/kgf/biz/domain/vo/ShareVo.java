package org.dromara.kgf.biz.domain.vo;

/** 订单分账中一方的所得（分）；partyType 为 creator / platform / outlet / promoter。 */
public record ShareVo(String partyType, int amountFen) {
}
