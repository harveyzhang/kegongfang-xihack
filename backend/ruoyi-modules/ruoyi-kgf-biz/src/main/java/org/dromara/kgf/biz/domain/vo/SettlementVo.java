package org.dromara.kgf.biz.domain.vo;

/** 结算明细：partyRef 为创作者用户 ID / 渠道 ID / platform，partyName 为可读名称。 */
public record SettlementVo(String partyType, String partyRef, String partyName, int amountFen, int ruleVersion) {
}
