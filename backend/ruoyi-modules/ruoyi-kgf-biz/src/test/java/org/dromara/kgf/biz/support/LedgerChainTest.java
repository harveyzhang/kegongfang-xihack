package org.dromara.kgf.biz.support;

import org.dromara.kgf.biz.domain.KgfLedgerEntry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 存证哈希、链、签名，以及篡改后失败。 */
@Tag("dev")
class LedgerChainTest {

    private KeyPair keys;
    private List<KgfLedgerEntry> chain;

    @BeforeEach
    void setUp() throws Exception {
        keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        chain = new ArrayList<>();
        KgfLedgerEntry last = null;
        for (int i = 1; i <= 3; i++) {
            KgfLedgerEntry entry = LedgerChain.next(last, "course", 1000L + i, LedgerCrypto.sha256Hex("内容" + i),
                new Date(1_700_000_000_000L + i * 1000L + 7), keys.getPrivate());
            entry.setId(9000L + i);
            chain.add(entry);
            last = entry;
        }
    }

    @Test
    void sha256MatchesTheKnownVector() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", LedgerCrypto.sha256Hex("abc"));
        assertEquals(64, LedgerCrypto.ZERO_HASH.length());
    }

    @Test
    void entryHashIsTheHashOfTheSixFieldsJoinedByPipes() {
        assertEquals(LedgerCrypto.sha256Hex("1|course|42|c|p|1700000000123"),
            LedgerCrypto.entryHash(1, "course", 42, "c", "p", 1_700_000_000_123L));
    }

    @Test
    void firstEntryStartsFromZeroAndLaterOnesLinkToThePreviousHash() {
        assertEquals(1L, chain.get(0).getSeq());
        assertEquals(LedgerCrypto.ZERO_HASH, chain.get(0).getPrevHash());
        assertEquals(chain.get(0).getEntryHash(), chain.get(1).getPrevHash());
        assertEquals(chain.get(1).getEntryHash(), chain.get(2).getPrevHash());
        assertEquals(3L, chain.get(2).getSeq());
        assertEquals(LedgerChain.hashOf(chain.get(1)), chain.get(1).getEntryHash());
        assertNotEquals(chain.get(0).getEntryHash(), chain.get(1).getEntryHash());
    }

    @Test
    void signatureIsEd25519OverTheEntryHashText() {
        KgfLedgerEntry entry = chain.get(0);
        assertTrue(LedgerCrypto.verify(keys.getPublic(), entry.getEntryHash(), entry.getSignature()));
        assertFalse(LedgerCrypto.verify(keys.getPublic(), entry.getEntryHash() + "0", entry.getSignature()));
        assertFalse(LedgerCrypto.verify(keys.getPublic(), entry.getEntryHash(), "不是 Base64"));
    }

    @Test
    void intactChainPassesForEveryEntry() {
        for (KgfLedgerEntry entry : chain) {
            LedgerChain.Result result = LedgerChain.verify(chain, entry.getId(), keys.getPublic());
            assertTrue(result.chain());
            assertTrue(result.signature());
        }
    }

    @Test
    void changingAnEntrysContentHashBreaksTheChainAndThatEntrysSignature() {
        chain.get(1).setContentHash(LedgerCrypto.sha256Hex("被篡改的内容"));
        LedgerChain.Result tampered = LedgerChain.verify(chain, chain.get(1).getId(), keys.getPublic());
        assertFalse(tampered.chain());
        assertFalse(tampered.signature());
        // 没动过的条目自己的签名仍然有效，但整链已经不可信
        LedgerChain.Result other = LedgerChain.verify(chain, chain.get(0).getId(), keys.getPublic());
        assertFalse(other.chain());
        assertTrue(other.signature());
    }

    @Test
    void forgingTheStoredEntryHashIsCaughtByRecomputation() {
        chain.get(2).setEntryHash(LedgerCrypto.sha256Hex("伪造"));
        LedgerChain.Result result = LedgerChain.verify(chain, chain.get(2).getId(), keys.getPublic());
        assertFalse(result.chain());
        // 验签用的是重算出来的哈希，所以原签名仍然有效；整链不通过就足以让核验失败
        assertTrue(result.signature());
    }

    @Test
    void brokenLinksGapsAndWrongGenesisAreDetected() throws Exception {
        chain.get(2).setPrevHash(LedgerCrypto.sha256Hex("别的"));
        assertFalse(LedgerChain.verify(chain, chain.get(0).getId(), keys.getPublic()).chain());

        setUp();
        chain.remove(1);
        assertFalse(LedgerChain.verify(chain, chain.get(0).getId(), keys.getPublic()).chain());

        setUp();
        chain.get(0).setPrevHash("1".repeat(64));
        assertFalse(LedgerChain.verify(chain, chain.get(0).getId(), keys.getPublic()).chain());
    }

    @Test
    void aDifferentPublicKeyFailsTheSignatureButNotTheChain() throws Exception {
        KeyPair other = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        LedgerChain.Result result = LedgerChain.verify(chain, chain.get(1).getId(), other.getPublic());
        assertTrue(result.chain());
        assertFalse(result.signature());
    }

    @Test
    void unknownEntryOrEmptyChainFailsBothChecks() {
        LedgerChain.Result unknown = LedgerChain.verify(chain, 1L, keys.getPublic());
        assertFalse(unknown.chain());
        assertFalse(unknown.signature());
        LedgerChain.Result empty = LedgerChain.verify(List.of(), 9001L, keys.getPublic());
        assertFalse(empty.chain());
        assertFalse(empty.signature());
    }
}
