package org.dromara.kgf.biz.config;

import cn.dev33.satoken.config.SaTokenConfig;
import org.dromara.kgf.biz.support.LedgerCrypto;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.PublicKey;

/**
 * 启动校验：登录令牌（JWT）签名密钥必须来自环境变量 KGF_JWT_SECRET，且足够强；
 * 存证签名密钥对必须来自环境变量 KGF_LEDGER_PRIVATE_KEY 与 KGF_LEDGER_PUBLIC_KEY，且是成对的 Ed25519 密钥。
 * <p>
 * 校验的是 Sa-Token 实际绑定到的值。application.yml 里的 ${KGF_JWT_SECRET} 在变量缺失时，
 * Spring Boot 的属性绑定不会报错，而是把 "${KGF_JWT_SECRET}" 原文当作密钥，所以必须在这里显式拒绝。
 * <p>
 * 在 Bean 初始化阶段抛出异常，早于 Web 服务器绑定端口；不要改成 ApplicationRunner（那时端口已经打开）。
 */
@Component
public class KgfSecretGuard implements InitializingBean {

    /** 最小长度；openssl rand -hex 32 生成 64 个字符。 */
    static final int MIN_LENGTH = 32;

    /** 仓库里曾经的公开默认值（上游示例），任何情况下都不允许使用。 */
    private static final String PUBLIC_DEFAULT = "abcdefghijklmnopqrstuvwxyz";

    /** 只写变量名与规则，绝不写入值。 */
    static final String ABORT_MESSAGE =
        "启动中止：环境变量 KGF_JWT_SECRET 未设置或不安全（至少 " + MIN_LENGTH + " 个字符，且不能使用仓库公开值）";

    /** 同样只写变量名与规则，绝不写入值。 */
    static final String LEDGER_ABORT_MESSAGE =
        "启动中止：环境变量 KGF_LEDGER_PRIVATE_KEY 与 KGF_LEDGER_PUBLIC_KEY 未设置或无效"
            + "（Ed25519 密钥的 Base64 DER：私钥 PKCS#8、公钥 X.509，且必须成对）";

    private final SaTokenConfig saTokenConfig;
    private final KgfLedgerProperties ledgerProperties;

    public KgfSecretGuard(SaTokenConfig saTokenConfig, KgfLedgerProperties ledgerProperties) {
        this.saTokenConfig = saTokenConfig;
        this.ledgerProperties = ledgerProperties;
    }

    @Override
    public void afterPropertiesSet() {
        requireStrong(saTokenConfig.getJwtSecretKey());
        requireLedgerKeys(ledgerProperties.getPrivateKey(), ledgerProperties.getPublicKey());
    }

    /**
     * 规则本体（纯方法，便于单测）：空、空白、含未解析占位符 "${"、等于仓库公开值、短于 {@link #MIN_LENGTH} 都拒绝。
     * 抛出的消息不含传入的值。
     */
    static void requireStrong(String secret) {
        boolean weak = secret == null
            || secret.isBlank()
            || secret.contains("${")
            || PUBLIC_DEFAULT.equals(secret)
            || secret.length() < MIN_LENGTH;
        if (weak) {
            throw new IllegalStateException(ABORT_MESSAGE);
        }
    }

    /**
     * 存证密钥规则（纯方法，便于单测）：两个值都必须非空、不含未解析的 "${" 占位符，能解码为 Ed25519 的
     * PKCS#8 私钥与 X.509 公钥，并且用私钥签名的内容能被公钥验过。抛出的消息不含传入的值。
     */
    static void requireLedgerKeys(String privateKey, String publicKey) {
        if (isUnset(privateKey) || isUnset(publicKey)) {
            throw new IllegalStateException(LEDGER_ABORT_MESSAGE);
        }
        try {
            PrivateKey signer = LedgerCrypto.privateKey(privateKey);
            PublicKey verifier = LedgerCrypto.publicKey(publicKey);
            String probe = "kgf-ledger-key-selfcheck";
            if (!LedgerCrypto.verify(verifier, probe, LedgerCrypto.sign(signer, probe))) {
                throw new IllegalStateException(LEDGER_ABORT_MESSAGE);
            }
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            // 不带原因，避免把解析异常里的片段带出去
            throw new IllegalStateException(LEDGER_ABORT_MESSAGE);
        } catch (IllegalStateException e) {
            throw new IllegalStateException(LEDGER_ABORT_MESSAGE);
        }
    }

    private static boolean isUnset(String value) {
        return value == null || value.isBlank() || value.contains("${");
    }
}
