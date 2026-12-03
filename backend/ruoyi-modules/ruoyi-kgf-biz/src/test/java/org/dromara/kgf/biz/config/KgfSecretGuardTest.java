package org.dromara.kgf.biz.config;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

@Tag("dev")
class KgfSecretGuardTest {

    private static final String ABORT_MESSAGE =
        "启动中止：环境变量 KGF_JWT_SECRET 未设置或不安全（至少 32 个字符，且不能使用仓库公开值）";

    /** 生成指定长度、只含字母数字、不含 "${" 的测试值（不是任何真实密钥）。 */
    private static String ofLength(int length) {
        return "Zq7Lm2Xv9K".repeat(7).substring(0, length);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "      ", "\t\r\n"})
    void rejectsNullAndBlank(String value) {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> KgfSecretGuard.requireStrong(value));
        assertEquals(ABORT_MESSAGE, e.getMessage());
    }

    @Test
    void rejectsBlankEvenWhenLongEnough() {
        // 长度已达标，只能靠"空白"规则拦下
        IllegalStateException e = assertThrows(IllegalStateException.class,
            () -> KgfSecretGuard.requireStrong(" ".repeat(40)));
        assertEquals(ABORT_MESSAGE, e.getMessage());
    }

    @ParameterizedTest
    @MethodSource("unsafeValues")
    void rejectsUnsafeValuesWithoutLeakingThem(String value) {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> KgfSecretGuard.requireStrong(value));
        assertEquals(ABORT_MESSAGE, e.getMessage());
        assertFalse(e.getMessage().contains(value), "异常消息不能包含传入的值");
    }

    static Stream<String> unsafeValues() {
        return Stream.of(
            "${KGF_JWT_SECRET}",            // 占位符无法解析时 Spring Boot 保留的原文
            "abcdefghijklmnopqrstuvwxyz",   // 仓库里曾经的公开默认值
            ofLength(31),                   // 只差 1 位
            ofLength(40) + "${HOME}"        // 够长，但含未解析的占位符
        );
    }

    @ParameterizedTest
    @MethodSource("strongValues")
    void acceptsStrongValues(String value) {
        assertDoesNotThrow(() -> KgfSecretGuard.requireStrong(value));
    }

    static Stream<String> strongValues() {
        return Stream.of(
            ofLength(32),                   // 边界：恰好 32 个字符
            "0123456789abcdef".repeat(4)    // 64 位十六进制，即 openssl rand -hex 32 的形态
        );
    }

    // ---- 存证密钥 ----

    private static final String LEDGER_ABORT_MESSAGE =
        "启动中止：环境变量 KGF_LEDGER_PRIVATE_KEY 与 KGF_LEDGER_PUBLIC_KEY 未设置或无效"
            + "（Ed25519 密钥的 Base64 DER：私钥 PKCS#8、公钥 X.509，且必须成对）";

    /** 每次现生成的测试密钥对（不是任何真实密钥）：[私钥 Base64, 公钥 Base64]。 */
    private static String[] newPair() throws Exception {
        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        return new String[]{
            Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()),
            Base64.getEncoder().encodeToString(pair.getPublic().getEncoded())};
    }

    @Test
    void acceptsMatchingLedgerKeyPair() throws Exception {
        String[] pair = newPair();
        assertDoesNotThrow(() -> KgfSecretGuard.requireLedgerKeys(pair[0], pair[1]));
    }

    @Test
    void rejectsMissingBlankOrPlaceholderLedgerKeys() throws Exception {
        String[] pair = newPair();
        for (String bad : new String[]{null, "", "   ", "${KGF_LEDGER_PRIVATE_KEY}"}) {
            IllegalStateException privateMissing = assertThrows(IllegalStateException.class,
                () -> KgfSecretGuard.requireLedgerKeys(bad, pair[1]));
            assertEquals(LEDGER_ABORT_MESSAGE, privateMissing.getMessage());
            IllegalStateException publicMissing = assertThrows(IllegalStateException.class,
                () -> KgfSecretGuard.requireLedgerKeys(pair[0], bad));
            assertEquals(LEDGER_ABORT_MESSAGE, publicMissing.getMessage());
        }
    }

    @Test
    void rejectsMismatchedOrMalformedLedgerKeysWithoutLeakingThem() throws Exception {
        String[] first = newPair();
        String[] second = newPair();
        IllegalStateException mismatched = assertThrows(IllegalStateException.class,
            () -> KgfSecretGuard.requireLedgerKeys(first[0], second[1]));
        assertEquals(LEDGER_ABORT_MESSAGE, mismatched.getMessage());

        String garbage = "not-base64-!!";
        IllegalStateException malformed = assertThrows(IllegalStateException.class,
            () -> KgfSecretGuard.requireLedgerKeys(garbage, first[1]));
        assertEquals(LEDGER_ABORT_MESSAGE, malformed.getMessage());
        assertFalse(malformed.getMessage().contains(garbage));

        // 能解码但不是密钥
        String notAKey = Base64.getEncoder().encodeToString("hello".getBytes());
        assertThrows(IllegalStateException.class, () -> KgfSecretGuard.requireLedgerKeys(notAKey, notAKey));
        // 私钥与公钥填反
        assertThrows(IllegalStateException.class, () -> KgfSecretGuard.requireLedgerKeys(first[1], first[0]));
    }
}
