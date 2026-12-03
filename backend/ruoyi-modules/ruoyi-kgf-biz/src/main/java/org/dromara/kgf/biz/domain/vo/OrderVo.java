package org.dromara.kgf.biz.domain.vo;

import org.dromara.kgf.biz.domain.KgfOrder;

import java.util.Date;

/** 订单列表项（金额为整数分）。 */
public record OrderVo(Long id, String orderNo, String orderType, Long courseId, String courseTitle, String buyerName,
                      int amountFen, String status, String trackCode, Long promoterChannelId, String promoterName,
                      Long outletChannelId, String outletName, Long ledgerEntryId, Date createTime) {

    public static OrderVo from(KgfOrder o, String promoterName, String outletName) {
        return new OrderVo(o.getId(), o.getOrderNo(), o.getOrderType(), o.getCourseId(),
            o.getCourseTitle() == null ? "" : o.getCourseTitle(), o.getBuyerName(),
            o.getAmountFen() == null ? 0 : o.getAmountFen(), o.getStatus(), o.getTrackCode(), o.getPromoterChannelId(),
            promoterName, o.getOutletChannelId(), outletName, o.getLedgerEntryId(), o.getCreateTime());
    }
}
