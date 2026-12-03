package org.dromara.kgf.biz.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 订单与分发的小工具：金额文本、随机码与订单号、CSV（BOM 与公式注入防护）、授权内容的规范化 JSON。 */
@Tag("dev")
class MoneyCodesCsvLicenseTest {

    @Test
    void moneyIsFormattedFromIntegerFenWithoutFloatingPoint() {
        assertEquals("0.00", Money.yuan(0));
        assertEquals("0.05", Money.yuan(5));
        assertEquals("0.50", Money.yuan(50));
        assertEquals("99.00", Money.yuan(9900));
        assertEquals("14.85", Money.yuan(1485));
        assertEquals("990.00", Money.yuan(99_000));
        assertEquals("-1.50", Money.yuan(-150));
        assertEquals("21474836.47", Money.yuan(Integer.MAX_VALUE));
    }

    @Test
    void randomCodesUseTheUnambiguousAlphabetAndTheRightLength() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 2000; i++) {
            String code = Codes.random();
            assertEquals(8, code.length());
            assertTrue(code.chars().allMatch(c -> Codes.ALPHABET.indexOf(c) >= 0), code);
            seen.add(code);
        }
        assertTrue(seen.size() > 1990, "2000 个码里几乎没有重复");
        assertTrue(Codes.ALPHABET.chars().noneMatch(c -> "IO01".indexOf(c) >= 0));
    }

    @Test
    void orderNumbersCarryTheTimestampAndFourRandomCharacters() {
        String no = Codes.orderNo(LocalDateTime.of(2026, 10, 3, 16, 25, 7));
        assertEquals(21, no.length());
        assertTrue(no.startsWith("KGF20261003162507"), no);
        assertTrue(no.substring(17).chars().allMatch(c -> Codes.ALPHABET.indexOf(c) >= 0));
    }

    @Test
    void csvStartsWithAUtf8BomUsesCrlfAndQuotesSpecialCells() {
        byte[] bytes = CsvWriter.write(List.of("订单号", "买家"), List.of(
            List.of("KGF1", "示例,培训\"机构\""), List.of("KGF2", "两行\n文字")));
        assertEquals((byte) 0xEF, bytes[0]);
        assertEquals((byte) 0xBB, bytes[1]);
        assertEquals((byte) 0xBF, bytes[2]);
        String text = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        assertEquals("订单号,买家\r\nKGF1,\"示例,培训\"\"机构\"\"\"\r\nKGF2,\"两行\n文字\"\r\n", text);
    }

    @ParameterizedTest
    @ValueSource(strings = {"=HYPERLINK(\"http://x\")", "+1+1", "@SUM(A1:A2)", "-2+3", "\tcmd", "\rcmd"})
    void cellsThatExcelWouldRunAsFormulasAreDefused(String dangerous) {
        String cell = CsvWriter.cell(dangerous);
        String unquoted = cell.startsWith("\"") ? cell.substring(1) : cell;
        assertTrue(unquoted.startsWith("'"), "应补单引号：" + cell);
    }

    @Test
    void plainNumbersAndOrdinaryTextAreNotChanged() {
        assertEquals("-5", CsvWriter.cell("-5"));
        assertEquals("99.00", CsvWriter.cell("99.00"));
        assertEquals("示例连锁·西安高新店", CsvWriter.cell("示例连锁·西安高新店"));
        assertEquals("", CsvWriter.cell(null));
        assertEquals("a=b", CsvWriter.cell("a=b"));
    }

    @Test
    void licenseJsonIsCanonicalSoItsHashCanBeRecomputed() throws Exception {
        String a = LicenseContent.json("KGF1", "org_license", 2106283893991686146L, "课程", 1, "示例培训机构",
            LicenseContent.scope("org_license"), 99_000, 1_759_478_400_123L);
        String b = LicenseContent.json("KGF1", "org_license", 2106283893991686146L, "课程", 1, "示例培训机构",
            LicenseContent.scope("org_license"), 99_000, 1_759_478_400_123L);
        assertEquals(a, b);
        assertEquals(LedgerCrypto.sha256Hex(a), LedgerCrypto.sha256Hex(b));
        // 键字典序、无空白、课程 ID 按字符串
        assertTrue(a.startsWith("{\"amountFen\":99000,\"courseId\":\"2106283893991686146\",\"courseTitle\":\"课程\",\"courseVersion\":1,"
            + "\"issuedAt\":1759478400123,\"licensee\":\"示例培训机构\",\"orderNo\":\"KGF1\",\"orderType\":\"org_license\",\"scope\":"), a);
        JsonNode node = new ObjectMapper().readTree(a);
        assertEquals("示例培训机构", node.get("licensee").asText());
        // 任何一个字段变了，哈希就变
        String changed = LicenseContent.json("KGF1", "org_license", 2106283893991686146L, "课程", 1, "示例培训机构甲",
            LicenseContent.scope("org_license"), 99_000, 1_759_478_400_123L);
        assertTrue(!LedgerCrypto.sha256Hex(a).equals(LedgerCrypto.sha256Hex(changed)));
    }

    @Test
    void licenseScopeExistsOnlyForLicenseOrders() {
        assertTrue(LicenseContent.scope("org_license").startsWith("机构授权"));
        assertTrue(LicenseContent.scope("commercial_license").startsWith("商用授权"));
        assertThrows(IllegalArgumentException.class, () -> LicenseContent.scope("course"));
    }
}
