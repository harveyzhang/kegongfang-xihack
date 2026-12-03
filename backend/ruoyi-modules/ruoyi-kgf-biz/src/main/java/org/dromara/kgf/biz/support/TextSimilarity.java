package org.dromara.kgf.biz.support;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 语音自检用的文本相似度：similarity = 1 − 归一化编辑距离（编辑距离 ÷ 两边较长的词元数）。
 * 归一化：NFKC（全角转半角）、转小写、去掉标点与空白；中文、日文按字，英文按词。
 */
public final class TextSimilarity {

    /** 相似度达到该值，识别回测才算通过。 */
    public static final double PASS_THRESHOLD = 0.85;

    private TextSimilarity() {
    }

    /** 归一化后的词元：zh / ja 为单个字（字母、数字、汉字、假名），en 为单词（撇号去掉，其余标点当分隔）。 */
    public static List<String> tokens(String text, String lang) {
        String normalized = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        List<String> tokens = new ArrayList<>();
        if ("en".equals(lang)) {
            String cleaned = normalized.replaceAll("['’`]", "").replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
            if (!cleaned.isEmpty()) {
                tokens.addAll(Arrays.asList(cleaned.split(" ")));
            }
        } else {
            normalized.codePoints().filter(Character::isLetterOrDigit)
                .forEach(codePoint -> tokens.add(new String(Character.toChars(codePoint))));
        }
        return tokens;
    }

    /** 词元序列的 Levenshtein 编辑距离（插入、删除、替换各算 1）。 */
    public static int editDistance(List<String> a, List<String> b) {
        int[] previous = new int[b.size() + 1];
        int[] current = new int[b.size() + 1];
        for (int j = 0; j <= b.size(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= a.size(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.size(); j++) {
                int substitution = previous[j - 1] + (a.get(i - 1).equals(b.get(j - 1)) ? 0 : 1);
                current[j] = Math.min(substitution, Math.min(previous[j] + 1, current[j - 1] + 1));
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.size()];
    }

    /** 两段文本的相似度，0–1；两边都为空算 1，只有一边为空算 0。 */
    public static double similarity(String expected, String actual, String lang) {
        List<String> a = tokens(expected, lang);
        List<String> b = tokens(actual, lang);
        int longest = Math.max(a.size(), b.size());
        if (longest == 0) {
            return 1.0;
        }
        if (a.isEmpty() || b.isEmpty()) {
            return 0.0;
        }
        // (最长 − 距离) ÷ 最长：一次除法，恰好 17/20 时与字面量 0.85 完全相等，不会因舍入在阈值上误判
        return (double) (longest - editDistance(a, b)) / longest;
    }
}
