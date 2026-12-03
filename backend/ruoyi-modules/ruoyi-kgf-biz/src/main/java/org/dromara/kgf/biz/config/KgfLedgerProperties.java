package org.dromara.kgf.biz.config;

import lombok.Data;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 存证签名密钥，前缀 kgf.ledger；只经环境变量 KGF_LEDGER_PRIVATE_KEY / KGF_LEDGER_PUBLIC_KEY 注入，不落库、不进日志。
 */
@Data
@ConfigurationProperties(prefix = "kgf.ledger")
public class KgfLedgerProperties {

    /** Ed25519 私钥，PKCS#8 DER 的 Base64。 */
    @ToString.Exclude
    private String privateKey = "";

    /** Ed25519 公钥，X.509 DER 的 Base64。 */
    @ToString.Exclude
    private String publicKey = "";
}
