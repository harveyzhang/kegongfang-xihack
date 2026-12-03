package org.dromara.kgf.biz.support;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.junit.jupiter.api.Assertions.*;

@Tag("dev")
class DocumentTextExtractorTest {
    @Test void retainsTextAndRejectsUnsupportedExtensions() {
        assertEquals("讲师资料", DocumentTextExtractor.extract("资料.TXT", "讲师资料".getBytes(StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class, () -> DocumentTextExtractor.extract("资料.exe", new byte[]{1}));
        assertThrows(IllegalArgumentException.class, () -> DocumentTextExtractor.extract("资料.txt", new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> DocumentTextExtractor.extract("资料.pdf", new byte[DocumentTextExtractor.MAX_BINARY_BYTES + 1]));
    }
    @Test void extractsDocxParagraphsAndTableCellsInOrder() throws Exception {
        byte[] file = docx("<w:p><w:r><w:t>第一课</w:t></w:r></w:p><w:tbl><w:tr><w:tc><w:p><w:r><w:t>知识</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>练习</w:t></w:r></w:p></w:tc></w:tr></w:tbl>");
        String text = DocumentTextExtractor.extract("培训.docx", file);
        assertEquals(java.util.List.of("第一课", "知识", "练习"), DocParser.parse(text).paragraphs());
    }
    @Test void rejectsDocxExternalEntitiesAndOversizedContent() throws Exception {
        byte[] xml = ("<!DOCTYPE doc [<!ENTITY x SYSTEM 'file:///nonexistent-kgf-secret'>]><w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:body><w:p><w:r><w:t>&x;</w:t></w:r></w:p></w:body></w:document>").getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> DocumentTextExtractor.extract("bad.docx", zip(xml)));
        byte[] huge = docx("<w:p><w:r><w:t>" + "字".repeat(DocParser.MAX_CHARS + 1) + "</w:t></w:r></w:p>");
        assertThrows(IllegalArgumentException.class, () -> DocumentTextExtractor.extract("huge.docx", huge));
        assertThrows(IllegalArgumentException.class, () -> DocumentTextExtractor.extract("fake.docx", new byte[]{1,2,3}));
    }
    @Test void extractsTextPdfAndExplainsScansAndPasswords() throws Exception {
        assertTrue(DocumentTextExtractor.extract("lesson.pdf", pdf("A lesson about coffee.", false)).contains("A lesson about coffee."));
        var scan = assertThrows(IllegalArgumentException.class, () -> DocumentTextExtractor.extract("scan.pdf", pdf(null, false)));
        assertTrue(scan.getMessage().contains("OCR"));
        var locked = assertThrows(IllegalArgumentException.class, () -> DocumentTextExtractor.extract("locked.pdf", pdf("secret", true)));
        assertTrue(locked.getMessage().contains("密码"));
        assertThrows(IllegalArgumentException.class, () -> DocumentTextExtractor.extract("fake.pdf", "not pdf".getBytes()));
    }
    @Test void acceptsStrictDocxAndTimesOutParserWait() throws Exception {
        var strict = "<w:document xmlns:w='http://purl.oclc.org/ooxml/wordprocessingml/main'><w:body><w:p><w:r><w:t>严格文档</w:t></w:r></w:p></w:body></w:document>";
        assertEquals("严格文档", DocumentTextExtractor.extract("strict.docx", zip(strict.getBytes(StandardCharsets.UTF_8))));
        var exception = assertThrows(IllegalArgumentException.class, () -> DocumentTextExtractor.withinBudget(() -> {
            Thread.sleep(1000); return "late";
        }, java.time.Duration.ofMillis(20)));
        assertTrue(exception.getMessage().contains("超时"));
    }
    private static byte[] docx(String body) throws Exception {
        return zip(("<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:body>" + body + "</w:body></w:document>").getBytes(StandardCharsets.UTF_8));
    }
    private static byte[] zip(byte[] xml) throws Exception {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("word/document.xml")); zip.write(xml); zip.closeEntry();
        }
        return out.toByteArray();
    }
    private static byte[] pdf(String text, boolean encrypt) throws Exception {
        var out = new ByteArrayOutputStream();
        try (var doc = new PDDocument()) {
            var page = new PDPage(); doc.addPage(page);
            if (text != null) try (var content = new PDPageContentStream(doc, page)) {
                content.beginText(); content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(40, 700); content.showText(text); content.endText();
            }
            if (encrypt) doc.protect(new StandardProtectionPolicy("owner", "reader", new AccessPermission()));
            doc.save(out);
        }
        return out.toByteArray();
    }
}
