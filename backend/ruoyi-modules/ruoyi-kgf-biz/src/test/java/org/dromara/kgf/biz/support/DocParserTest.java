package org.dromara.kgf.biz.support;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
class DocParserTest {

    @Test
    void splitsOnBlankLinesAndNumbersParagraphs() {
        DocParser.ParsedDoc doc = DocParser.parse("第一段\n仍属第一段\n\n\n第二段\n  \n第三段\n");
        assertEquals(List.of("第一段\n仍属第一段", "第二段", "第三段"), doc.paragraphs());
        assertEquals("P1", DocParser.label(0));
        assertEquals("P3", DocParser.label(2));
        assertEquals("第一段\n仍属第一段\n\n第二段\n\n第三段", doc.fullText());
    }

    @Test
    void normalizesWhitespaceAndLineEndings() {
        DocParser.ParsedDoc doc = DocParser.parse("\uFEFF  甲　乙\t丙  \r\n\r\n 丁 \r\n");
        assertEquals(List.of("甲 乙 丙", "丁"), doc.paragraphs());
    }

    @Test
    void hashIsStableAcrossWhitespaceVariants() {
        DocParser.ParsedDoc a = DocParser.parse("甲\n\n乙");
        DocParser.ParsedDoc b = DocParser.parse("  甲  \r\n\r\n\r\n\r\n乙  \r\n");
        assertEquals(a.sha256(), b.sha256());
        assertEquals(LedgerCrypto.sha256Hex(a.fullText()), a.sha256());
        assertEquals(64, a.sha256().length());
        assertEquals(a.paragraphs(), DocParser.splitFullText(a.fullText()));
    }

    @Test
    void rejectsEmptyAndOverlongText() {
        assertThrows(IllegalArgumentException.class, () -> DocParser.parse(null));
        assertThrows(IllegalArgumentException.class, () -> DocParser.parse(""));
        assertThrows(IllegalArgumentException.class, () -> DocParser.parse(" \n\n \t \n"));
        String tooLong = "字".repeat(DocParser.MAX_CHARS + 1);
        assertThrows(IllegalArgumentException.class, () -> DocParser.parse(tooLong));
        // 恰好等于上限可以
        assertEquals(1, DocParser.parse("字".repeat(DocParser.MAX_CHARS)).paragraphs().size());
    }

    @Test
    void numberedPutsLabelBeforeEachParagraph() {
        assertEquals("[P1] 甲\n[P2] 乙丙", DocParser.numbered(List.of("甲", "乙丙")));
    }

    @Test
    void decodesUtf8WithBomAndFallsBackToGb18030() {
        byte[] utf8 = "\uFEFF中文资料".getBytes(StandardCharsets.UTF_8);
        assertEquals("中文资料", DocParser.decode(utf8));
        byte[] gbk = "中文资料".getBytes(Charset.forName("GB18030"));
        assertEquals("中文资料", DocParser.decode(gbk));
    }

    /** 示例资料：10–14 段，且不含关键词合规的阻断词与警告词（规格第 6 节）。 */
    @Test
    void sampleMaterialMeetsTheSpec() throws IOException {
        Path sample = Path.of("../../script/sample/示例连锁门店新员工操作规范.md");
        Assumptions.assumeTrue(Files.exists(sample), "示例资料不在预期位置，跳过");
        DocParser.ParsedDoc doc = DocParser.parse(DocParser.decode(Files.readAllBytes(sample)));
        int count = doc.paragraphs().size();
        assertTrue(count >= 10 && count <= 14, "段数应为 10–14，实际 " + count);
        Map<String, String> byLocation = doc.paragraphs().stream()
            .collect(Collectors.toMap(p -> "P" + (doc.paragraphs().indexOf(p) + 1), p -> p));
        assertEquals(List.of(), ComplianceKeywords.scan(byLocation), "示例资料不应命中任何关键词");
        assertTrue(doc.fullText().contains("示例连锁企业"));
    }
}
