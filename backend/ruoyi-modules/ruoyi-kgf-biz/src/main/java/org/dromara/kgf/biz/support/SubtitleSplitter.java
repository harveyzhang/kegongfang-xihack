package org.dromara.kgf.biz.support;

import org.dromara.kgf.ai.minimax.speech.SubtitleSegment;

import java.util.ArrayList;
import java.util.List;

/**
 * 字幕：把讲稿按句末标点切句，并在语音接口给不出足够字幕时，按字数比例把音频总时长分配到各句。
 * 规则（规格第 2 节）：语音接口返回的字幕段数少于句数时，改用「切句 + 按字数比例分配时长」。
 */
public final class SubtitleSplitter {

    /** 一行字幕：文本与起止时间（毫秒，相对音频起点）。字段名即对外 JSON 的键 {text,startMs,endMs}。 */
    public record Line(String text, long startMs, long endMs) {
    }

    /** 句末标点（中日文全角与英文）；英文句点另做判断，避免切断小数。 */
    private static final String TERMINATORS = "。！？；…!?;";
    /** 句末标点后紧跟的右引号与括号，归入前一句。 */
    private static final String CLOSERS = "”’」』）)】》\"'";
    /** 按汉字大致 250 毫秒 / 字估算时长，仅在既没有音频时长也没有字幕时间时兜底。 */
    private static final long FALLBACK_MS_PER_CHAR = 250;

    private SubtitleSplitter() {
    }

    /** 按句末标点与换行切句，标点留在句尾；空白句丢弃。 */
    public static List<String> sentences(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        StringBuilder current = new StringBuilder();
        int n = text.length();
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') {
                flush(current, out);
                continue;
            }
            current.append(c);
            boolean ends = TERMINATORS.indexOf(c) >= 0
                || (c == '.' && (i + 1 >= n || Character.isWhitespace(text.charAt(i + 1))));
            if (ends) {
                while (i + 1 < n && (TERMINATORS.indexOf(text.charAt(i + 1)) >= 0
                    || CLOSERS.indexOf(text.charAt(i + 1)) >= 0 || text.charAt(i + 1) == '.')) {
                    current.append(text.charAt(++i));
                }
                flush(current, out);
            }
        }
        flush(current, out);
        return out;
    }

    /** 按字数（不含空白）比例把 totalMs 分配给各句；首句从 0 起、末句恰好止于 totalMs，相邻句首尾相接。 */
    public static List<Line> allocate(List<String> sentences, long totalMs) {
        List<Line> lines = new ArrayList<>();
        if (sentences.isEmpty() || totalMs <= 0) {
            return lines;
        }
        long totalWeight = 0;
        for (String sentence : sentences) {
            totalWeight += weight(sentence);
        }
        long cumulative = 0;
        long start = 0;
        for (int i = 0; i < sentences.size(); i++) {
            cumulative += weight(sentences.get(i));
            long end = i == sentences.size() - 1 ? totalMs : Math.round((double) totalMs * cumulative / totalWeight);
            lines.add(new Line(sentences.get(i), start, end));
            start = end;
        }
        return lines;
    }

    /**
     * 生成最终字幕：接口返回的段数不少于句数、且时间戳合理时，用接口的字幕；否则按句切分并按字数比例分配。
     * durationMs 为音频时长；为 0 时用接口字幕的末尾时间，再不行按字数估算。
     */
    public static List<Line> build(String text, List<SubtitleSegment> api, long durationMs) {
        List<String> sentences = sentences(text);
        if (usable(api, sentences.size())) {
            List<Line> lines = new ArrayList<>();
            for (SubtitleSegment segment : api) {
                String segmentText = segment.text() == null ? "" : segment.text().strip();
                if (!segmentText.isEmpty()) {
                    lines.add(new Line(segmentText, segment.beginMs(), segment.endMs()));
                }
            }
            if (!lines.isEmpty()) {
                return lines;
            }
        }
        long total = durationMs;
        if (total <= 0 && api != null && !api.isEmpty()) {
            total = api.get(api.size() - 1).endMs();
        }
        if (total <= 0) {
            long chars = 0;
            for (String sentence : sentences) {
                chars += weight(sentence);
            }
            total = Math.max(1000, chars * FALLBACK_MS_PER_CHAR);
        }
        return allocate(sentences, total);
    }

    /** 接口字幕可用：段数不少于句数，且每段结束不早于开始、开始时间不倒退、整体有时长。 */
    static boolean usable(List<SubtitleSegment> api, int sentenceCount) {
        if (api == null || api.isEmpty() || api.size() < sentenceCount) {
            return false;
        }
        long previousStart = 0;
        for (SubtitleSegment segment : api) {
            if (segment.endMs() < segment.beginMs() || segment.beginMs() < previousStart) {
                return false;
            }
            previousStart = segment.beginMs();
        }
        return api.get(api.size() - 1).endMs() > 0;
    }

    private static long weight(String sentence) {
        long count = sentence.codePoints().filter(cp -> !Character.isWhitespace(cp)).count();
        return Math.max(1, count);
    }

    private static void flush(StringBuilder current, List<String> out) {
        String sentence = current.toString().strip();
        if (!sentence.isEmpty()) {
            out.add(sentence);
        }
        current.setLength(0);
    }
}
