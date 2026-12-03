package org.dromara.kgf.biz.support;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** 随机码：追踪码、渠道码（8 位，去掉容易看错的 I、O、0、1）与订单号。 */
public final class Codes {

    static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    public static final int CODE_LENGTH = 8;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DateTimeFormatter ORDER_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private Codes() {
    }

    /** 8 位大写字母与数字。 */
    public static String random() {
        return random(CODE_LENGTH);
    }

    static String random(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    /** 订单号：KGF + 下单时间（yyyyMMddHHmmss）+ 4 位随机码，共 21 位。 */
    public static String orderNo(LocalDateTime time) {
        return "KGF" + ORDER_TIME.format(time) + random(4);
    }
}
