package org.dromara.kgf.biz.support;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 资料解析：规整空白、按空行切段（编号 P1…Pn）、计算全文 SHA-256。P0 只处理 .md / .txt 文本。
 */
public final class DocParser {

    /** 全文字符数上限；过长的资料一次生成不稳，也会拖慢评测。 */
    public static final int MAX_CHARS = 30_000;

    /** 规整后的段落之间固定一个空行，{@link #splitFullText} 与之互逆。 */
    private static final String PARAGRAPH_SEPARATOR = "\n\n";

    private DocParser() {
    }

    /**
     * 解析结果。fullText 是规整后的全文（段与段之间一个空行）；paragraphs 与编号一一对应，第 i 段（从 0 起）编号为 P(i+1)。
     */
    public record ParsedDoc(String fullText, List<String> paragraphs, String sha256) {
    }

    public static ParsedDoc parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("资料内容为空");
        }
        String text = raw.replace("\r\n", "\n").replace('\r', '\n');
        List<String> paragraphs = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\n", -1)) {
            String normalized = normalizeLine(line);
            if (normalized.isEmpty()) {
                flush(lines, paragraphs);
            } else {
                lines.add(normalized);
            }
        }
        flush(lines, paragraphs);
        if (paragraphs.isEmpty()) {
            throw new IllegalArgumentException("资料内容为空");
        }
        String fullText = String.join(PARAGRAPH_SEPARATOR, paragraphs);
        if (fullText.length() > MAX_CHARS) {
            throw new IllegalArgumentException("资料过长（超过 " + MAX_CHARS / 10_000 + " 万字），请精简后再上传");
        }
        return new ParsedDoc(fullText, List.copyOf(paragraphs), LedgerCrypto.sha256Hex(fullText));
    }

    /** 把 {@link ParsedDoc#fullText()} 还原为段落列表。 */
    public static List<String> splitFullText(String fullText) {
        return List.of(fullText.split(PARAGRAPH_SEPARATOR));
    }

    /** 段落编号：第 index（从 0 起）段为 P(index+1)。 */
    public static String label(int index) {
        return "P" + (index + 1);
    }

    /** 提示词里的「编号原文」：每段一行起头 [Pn]。 */
    public static String numbered(List<String> paragraphs) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < paragraphs.size(); i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append('[').append(label(i)).append("] ").append(paragraphs.get(i));
        }
        return sb.toString();
    }

    /** 上传文件按 UTF-8 严格解码（去 BOM），失败再按 GB18030（Windows 记事本常见）解码。 */
    public static String decode(byte[] bytes) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString();
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("GB18030"));
        }
    }

    private static void flush(List<String> lines, List<String> paragraphs) {
        if (!lines.isEmpty()) {
            paragraphs.add(String.join("\n", lines));
            lines.clear();
        }
    }

    /** 控制字符、各类空白（含全角空格、不换行空格、零宽空格、BOM）折成单个空格并去首尾。 */
    private static String normalizeLine(String line) {
        return line.replaceAll("[\\p{Cntrl}\\s\\u00A0\\u3000\\u2000-\\u200B\\uFEFF]+", " ").trim();
    }
}
