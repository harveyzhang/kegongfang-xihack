package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.dromara.kgf.biz.config.KgfLedgerProperties;
import org.dromara.kgf.biz.domain.KgfLedgerEntry;
import org.dromara.kgf.biz.mapper.KgfLedgerEntryMapper;
import org.dromara.kgf.biz.support.LedgerChain;
import org.dromara.kgf.biz.support.LedgerCrypto;
import org.springframework.stereotype.Service;

import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.Date;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 存证链（全平台一条）：追加条目并签名、读出整链供核验。
 * 密钥来自 kgf.ledger.*（环境变量），启动校验见 KgfSecretGuard；这里首次使用时才解析，所以密钥有问题时由守卫先给出明确的启动错误。
 * 追加在 JVM 内串行（演示是单实例）；seq 上的唯一索引是并发写入的最后一道保险。
 */
@Service
@RequiredArgsConstructor
public class KgfLedgerService {

    private final KgfLedgerEntryMapper entryMapper;
    private final KgfLedgerProperties properties;
    private final ReentrantLock appendLock = new ReentrantLock();

    private volatile PrivateKey privateKey;
    private volatile PublicKey publicKey;

    /** 在链尾追加一条存证并返回（含已分配的 id）。 */
    public KgfLedgerEntry append(String objectType, long objectId, String contentHash) {
        appendLock.lock();
        try {
            KgfLedgerEntry last = entryMapper.selectOne(new LambdaQueryWrapper<KgfLedgerEntry>()
                .orderByDesc(KgfLedgerEntry::getSeq)
                .last("limit 1"));
            KgfLedgerEntry entry = LedgerChain.next(last, objectType, objectId, contentHash, new Date(), privateKey());
            entryMapper.insert(entry);
            return entry;
        } finally {
            appendLock.unlock();
        }
    }

    public KgfLedgerEntry find(Long id) {
        return id == null ? null : entryMapper.selectById(id);
    }

    /** 查询同一对象与内容哈希的既有条目，供发布重试复用，避免重复追加存证。 */
    public KgfLedgerEntry findByObject(String objectType, long objectId, String contentHash) {
        return entryMapper.selectOne(new LambdaQueryWrapper<KgfLedgerEntry>()
            .eq(KgfLedgerEntry::getObjectType, objectType)
            .eq(KgfLedgerEntry::getObjectId, objectId)
            .eq(KgfLedgerEntry::getContentHash, contentHash)
            .orderByDesc(KgfLedgerEntry::getSeq)
            .last("limit 1"));
    }

    /** 整链，按 seq 升序。 */
    public List<KgfLedgerEntry> chain() {
        return entryMapper.selectList(new LambdaQueryWrapper<KgfLedgerEntry>().orderByAsc(KgfLedgerEntry::getSeq));
    }

    public LedgerChain.Result verifyChain(Long entryId) {
        return LedgerChain.verify(chain(), entryId, publicKey());
    }

    /** 核验页展示的公钥（X.509 DER 的 Base64）。 */
    public String publicKeyBase64() {
        return properties.getPublicKey() == null ? "" : properties.getPublicKey().strip();
    }

    PrivateKey privateKey() {
        PrivateKey key = privateKey;
        if (key == null) {
            try {
                key = LedgerCrypto.privateKey(properties.getPrivateKey());
            } catch (GeneralSecurityException | RuntimeException e) {
                throw new IllegalStateException("存证私钥不可用，请检查环境变量 KGF_LEDGER_PRIVATE_KEY");
            }
            privateKey = key;
        }
        return key;
    }

    PublicKey publicKey() {
        PublicKey key = publicKey;
        if (key == null) {
            try {
                key = LedgerCrypto.publicKey(properties.getPublicKey());
            } catch (GeneralSecurityException | RuntimeException e) {
                throw new IllegalStateException("存证公钥不可用，请检查环境变量 KGF_LEDGER_PUBLIC_KEY");
            }
            publicKey = key;
        }
        return key;
    }
}
