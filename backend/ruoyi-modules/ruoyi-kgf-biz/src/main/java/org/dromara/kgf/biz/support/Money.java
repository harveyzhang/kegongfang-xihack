package org.dromara.kgf.biz.support;

/** 金额展示：整数「分」转「元」文本（两位小数，不经过浮点数）。 */
public final class Money {

    private Money() {
    }

    public static String yuan(long fen) {
        long abs = Math.abs(fen);
        return (fen < 0 ? "-" : "") + abs / 100 + "." + (abs % 100 < 10 ? "0" : "") + abs % 100;
    }
}
