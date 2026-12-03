package org.dromara.kgf.biz.support;

import org.dromara.kgf.biz.domain.KgfLedgerEntry;

import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.Date;
import java.util.List;

/**
 * 存证链的纯逻辑（不碰数据库）：生成下一条、从首条重算整链并验签。
 * 条目：entry_hash = SHA-256(seq|object_type|object_id|content_hash|prev_hash|created_at 毫秒)，
 * 首条 prev_hash 为 64 个 0，签名为 Ed25519 对 entry_hash 文本的签名。
 */
public final class LedgerChain {

    private LedgerChain() {
    }

    /** 在 last 之后接一条新条目（last 为 null 表示首条）；返回的条目还没有 id，由持久化时分配。 */
    public static KgfLedgerEntry next(KgfLedgerEntry last, String objectType, long objectId, String contentHash,
                                      Date createdAt, PrivateKey key) {
        KgfLedgerEntry entry = new KgfLedgerEntry();
        entry.setSeq(last == null ? 1L : last.getSeq() + 1);
        entry.setObjectType(objectType);
        entry.setObjectId(objectId);
        entry.setContentHash(contentHash);
        entry.setPrevHash(last == null ? LedgerCrypto.ZERO_HASH : last.getEntryHash());
        entry.setCreatedAt(createdAt);
        entry.setEntryHash(hashOf(entry));
        entry.setSignature(LedgerCrypto.sign(key, entry.getEntryHash()));
        return entry;
    }

    /** chain：整链从首条重算，序号连续、prev_hash 衔接、entry_hash 与重算一致；signature：目标条目的签名对重算出的哈希有效。 */
    public record Result(boolean chain, boolean signature) {
    }

    /** entries 须按 seq 升序、包含整条链；找不到 entryId 时两项都为 false。 */
    public static Result verify(List<KgfLedgerEntry> entries, Long entryId, PublicKey key) {
        boolean chain = !entries.isEmpty();
        boolean signature = false;
        String previousHash = LedgerCrypto.ZERO_HASH;
        long expectedSeq = 1;
        for (KgfLedgerEntry entry : entries) {
            String recomputed = hashOf(entry);
            boolean linked = entry.getSeq() != null && entry.getSeq() == expectedSeq
                && previousHash.equals(entry.getPrevHash())
                && recomputed.equals(entry.getEntryHash());
            if (!linked) {
                chain = false;
            }
            if (entryId != null && entryId.equals(entry.getId())) {
                signature = entry.getSignature() != null && LedgerCrypto.verify(key, recomputed, entry.getSignature());
            }
            previousHash = entry.getEntryHash() == null ? "" : entry.getEntryHash();
            expectedSeq++;
        }
        boolean found = entryId != null && entries.stream().anyMatch(e -> entryId.equals(e.getId()));
        return new Result(chain && found, signature && found);
    }

    /** 按条目的字段重算 entry_hash。 */
    public static String hashOf(KgfLedgerEntry entry) {
        return LedgerCrypto.entryHash(entry.getSeq() == null ? 0 : entry.getSeq(), String.valueOf(entry.getObjectType()),
            entry.getObjectId() == null ? 0 : entry.getObjectId(), String.valueOf(entry.getContentHash()),
            String.valueOf(entry.getPrevHash()), entry.getCreatedAt() == null ? 0 : entry.getCreatedAt().getTime());
    }
}
