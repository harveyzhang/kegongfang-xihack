package org.dromara.kgf.biz.support;

/** 小工具：按字符数截断（不劈开代理对）、失败原因入库。 */
public final class Texts {

    private static final java.util.regex.Pattern SOURCE_ANCHOR =
        java.util.regex.Pattern.compile("\\s*[\\[［]P\\d+[\\]］]", java.util.regex.Pattern.CASE_INSENSITIVE);

    private Texts() {
    }

    public static String truncate(String s, int max) {
        if (s == null || s.length() <= max) {
            return s;
        }
        int end = Character.isHighSurrogate(s.charAt(max - 1)) ? max - 1 : max;
        return s.substring(0, end);
    }

    /** 去掉只供后台出处核对的 [P3] 标记；课节 anchors 字段本身保留。 */
    public static String stripSourceAnchors(String s) {
        return s == null ? "" : SOURCE_ANCHOR.matcher(s).replaceAll("");
    }

    /** 失败原因入库：消息为空时退回异常类名，最多 1000 个字符（kgf_course.error_msg 的长度）。 */
    public static String errorMessage(Throwable e) {
        String message = e.getMessage();
        return truncate(message == null || message.isBlank() ? e.getClass().getSimpleName() : message, 1000);
    }
}
