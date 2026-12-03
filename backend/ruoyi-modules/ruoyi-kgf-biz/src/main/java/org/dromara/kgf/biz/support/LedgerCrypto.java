package org.dromara.kgf.biz.support;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HexFormat;

/**
 * 存证用到的密码学原语：SHA-256 十六进制摘要、条目哈希、Ed25519 签名与验签。
 * 私钥为 PKCS#8 DER 的 Base64，公钥为 X.509 DER 的 Base64。
 */
public final class LedgerCrypto {

    /** 首条存证的 prev_hash：64 个 0。 */
    public static final String ZERO_HASH = "0".repeat(64);

    private static final String ALGORITHM = "Ed25519";

    private LedgerCrypto() {
    }

    public static String sha256Hex(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("当前运行环境不支持 SHA-256", e);
        }
    }

    public static String sha256Hex(String text) {
        return sha256Hex(text.getBytes(StandardCharsets.UTF_8));
    }

    /** entry_hash = SHA-256(seq|object_type|object_id|content_hash|prev_hash|created_at 毫秒)，UTF-8，小写十六进制。 */
    public static String entryHash(long seq, String objectType, long objectId, String contentHash, String prevHash,
                                   long createdAtMillis) {
        return sha256Hex(seq + "|" + objectType + "|" + objectId + "|" + contentHash + "|" + prevHash + "|" + createdAtMillis);
    }

    public static PrivateKey privateKey(String base64Pkcs8) throws GeneralSecurityException {
        byte[] der = Base64.getDecoder().decode(base64Pkcs8.strip());
        return KeyFactory.getInstance(ALGORITHM).generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    public static PublicKey publicKey(String base64X509) throws GeneralSecurityException {
        byte[] der = Base64.getDecoder().decode(base64X509.strip());
        return KeyFactory.getInstance(ALGORITHM).generatePublic(new X509EncodedKeySpec(der));
    }

    /** 对 entry_hash 的小写十六进制文本（UTF-8 字节）签名，返回 Base64。 */
    public static String sign(PrivateKey key, String entryHash) {
        try {
            Signature signature = Signature.getInstance(ALGORITHM);
            signature.initSign(key);
            signature.update(entryHash.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(signature.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("存证签名失败", e);
        }
    }

    public static boolean verify(PublicKey key, String entryHash, String signatureBase64) {
        try {
            Signature signature = Signature.getInstance(ALGORITHM);
            signature.initVerify(key);
            signature.update(entryHash.getBytes(StandardCharsets.UTF_8));
            return signature.verify(Base64.getDecoder().decode(signatureBase64));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }
}
