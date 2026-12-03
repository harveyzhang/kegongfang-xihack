package org.dromara.kgf.biz.domain.vo;

import java.util.List;

/** 下单结果。授权类订单带 licenseUrl（相对路径 /p/license/{orderNo}），课程订单没有。 */
public record OrderResultVo(String orderNo, int amountFen, List<ShareVo> settlements, String licenseUrl) {
}
