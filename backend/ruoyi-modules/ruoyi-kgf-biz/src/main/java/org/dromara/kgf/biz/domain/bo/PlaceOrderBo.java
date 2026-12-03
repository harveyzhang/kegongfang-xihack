package org.dromara.kgf.biz.domain.bo;

import lombok.Data;

/**
 * 公开下单：orderType 取 course / org_license / commercial_license；
 * trackCode（分发链接追踪码）与 outletCode（网点码）可选；没有 trackCode 时按 sessionId 归因到该会话内最后一次点击。
 */
@Data
public class PlaceOrderBo {

    private Long courseId;
    private String orderType;
    private String sessionId;
    private String trackCode;
    private String outletCode;
    private String buyerName;
}
