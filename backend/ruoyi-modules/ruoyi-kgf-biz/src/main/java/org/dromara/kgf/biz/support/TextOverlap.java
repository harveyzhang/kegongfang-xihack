package org.dromara.kgf.biz.support;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * 出处覆盖率的重合算法：字符二元组（相邻两个字母 / 数字 / 汉字）。标点与空白把文本切成若干连续片段，二元组只在片段内取。
 * 知识点的重合率 = 知识点二元组中同时出现在锚点段落二元组并集里的比例。
 */
public final class TextOverlap {

    /** 重合率达到该值，知识点才算有出处。 */
    public static final double THRESHOLD = 0.30;

    private TextOverlap() {
    }

    public static Set<String> bigrams(String text) {
        Set<String> result = new HashSet<>();
        if (text == null) {
            return result;
        }
        int runStart = -1;
        for (int i = 0; i <= text.length(); i++) {
            boolean keep = i < text.length() && Character.isLetterOrDigit(text.charAt(i));
            if (keep && runStart < 0) {
                runStart = i;
            } else if (!keep && runStart >= 0) {
                String run = text.substring(runStart, i).toLowerCase();
                for (int j = 0; j + 1 < run.length(); j++) {
                    result.add(run.substring(j, j + 2));
                }
                runStart = -1;
            }
        }
        return result;
    }

    /** 知识点相对锚点段落的重合率；知识点不足两个字、或没有锚点文本时为 0。 */
    public static double ratio(String point, Collection<String> anchorTexts) {
        Set<String> pointGrams = bigrams(point);
        if (pointGrams.isEmpty() || anchorTexts == null || anchorTexts.isEmpty()) {
            return 0;
        }
        Set<String> anchorGrams = new HashSet<>();
        for (String anchorText : anchorTexts) {
            anchorGrams.addAll(bigrams(anchorText));
        }
        long hit = pointGrams.stream().filter(anchorGrams::contains).count();
        return (double) hit / pointGrams.size();
    }
}
