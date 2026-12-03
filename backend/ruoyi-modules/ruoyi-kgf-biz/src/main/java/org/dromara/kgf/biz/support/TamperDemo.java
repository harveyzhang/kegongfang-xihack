package org.dromara.kgf.biz.support;

/** 篡改演示：把讲稿第 1 个字替换为「＊」（全角星号），并能凭保存的原字还原。按码点处理，不会劈开代理对。 */
public final class TamperDemo {

    public static final String MARK = "＊";

    private TamperDemo() {
    }

    /** tampered 为篡改后的讲稿，original 为被替换掉的原字。 */
    public record Result(String tampered, String original) {
    }

    /** 讲稿为空时返回 null（没有可篡改的字）。 */
    public static Result tamper(String script) {
        if (script == null || script.isEmpty()) {
            return null;
        }
        int firstEnd = script.offsetByCodePoints(0, 1);
        return new Result(MARK + script.substring(firstEnd), script.substring(0, firstEnd));
    }

    /** 还原：讲稿仍以「＊」开头才替换回原字；否则（讲稿已被别处改过）原样返回，不乱改。 */
    public static String restore(String tamperedScript, String original) {
        if (tamperedScript == null || !tamperedScript.startsWith(MARK)) {
            return tamperedScript;
        }
        return (original == null ? "" : original) + tamperedScript.substring(MARK.length());
    }
}
