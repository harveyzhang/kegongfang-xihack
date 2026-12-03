package org.dromara.kgf.biz.support;

import org.dromara.kgf.biz.support.SettlementCalculator.Rule;
import org.dromara.kgf.biz.support.SettlementCalculator.Share;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
class SettlementCalculatorTest {

    /** 默认规则 v1：创作者 50 / 平台 20 / 网点 15 / 达人 15。 */
    private static final Rule DEFAULT = new Rule(1, 50, 20, 15, 15);

    private static long of(List<Share> shares, String party) {
        return shares.stream().filter(s -> s.partyType().equals(party)).mapToLong(Share::amountFen).sum();
    }

    private static boolean has(List<Share> shares, String party) {
        return shares.stream().anyMatch(s -> s.partyType().equals(party));
    }

    private static long total(List<Share> shares) {
        return shares.stream().mapToLong(Share::amountFen).sum();
    }

    @Test
    void theDemoOrderOf9900SplitsIntoTheFourExpectedShares() {
        List<Share> shares = SettlementCalculator.split(9900, DEFAULT, true, true);
        assertEquals(4950, of(shares, "creator"));
        assertEquals(1485, of(shares, "outlet"));
        assertEquals(1485, of(shares, "promoter"));
        assertEquals(1980, of(shares, "platform"));
        assertEquals(List.of("creator", "platform", "outlet", "promoter"), shares.stream().map(Share::partyType).toList());
    }

    @Test
    void nonPlatformPartiesAreFlooredAndThePlatformTakesTheRemainder() {
        // 9999：创作者 4999.5 → 4999，网点与达人 1499.85 → 1499，平台 = 9999 − 4999 − 1499 − 1499 = 2002（不是 20% 的 1999.8）
        List<Share> shares = SettlementCalculator.split(9999, DEFAULT, true, true);
        assertEquals(4999, of(shares, "creator"));
        assertEquals(1499, of(shares, "outlet"));
        assertEquals(1499, of(shares, "promoter"));
        assertEquals(2002, of(shares, "platform"));
        assertEquals(9999, total(shares));
    }

    @Test
    void aTinyOrderGivesEveryoneZeroAndThePlatformTheWholeAmount() {
        List<Share> shares = SettlementCalculator.split(1, DEFAULT, true, true);
        assertEquals(0, of(shares, "creator"));
        assertEquals(0, of(shares, "outlet"));
        assertEquals(0, of(shares, "promoter"));
        assertEquals(1, of(shares, "platform"));
    }

    @Test
    void aMissingPromoterMergesItsShareIntoThePlatformAndHasNoRow() {
        List<Share> shares = SettlementCalculator.split(9900, DEFAULT, false, true);
        assertEquals(4950, of(shares, "creator"));
        assertEquals(1485, of(shares, "outlet"));
        assertEquals(3465, of(shares, "platform"), "20% 加上并入的达人 15%");
        assertTrue(!has(shares, "promoter"));
        assertEquals(9900, total(shares));
    }

    @Test
    void aMissingOutletMergesItsShareIntoThePlatformAndHasNoRow() {
        List<Share> shares = SettlementCalculator.split(9900, DEFAULT, true, false);
        assertEquals(1485, of(shares, "promoter"));
        assertEquals(3465, of(shares, "platform"));
        assertTrue(!has(shares, "outlet"));
        assertEquals(9900, total(shares));
    }

    @Test
    void withNeitherPromoterNorOutletThePlatformKeepsEverythingButTheCreatorShare() {
        List<Share> shares = SettlementCalculator.split(9900, DEFAULT, false, false);
        assertEquals(List.of("creator", "platform"), shares.stream().map(Share::partyType).toList());
        assertEquals(4950, of(shares, "creator"));
        assertEquals(4950, of(shares, "platform"));
    }

    @Test
    void licenseOrdersUseTheSameRule() {
        List<Share> org = SettlementCalculator.split(99_000, DEFAULT, true, true);
        assertEquals(49_500, of(org, "creator"));
        assertEquals(14_850, of(org, "outlet"));
        assertEquals(14_850, of(org, "promoter"));
        assertEquals(19_800, of(org, "platform"));
        List<Share> commercial = SettlementCalculator.split(297_000, DEFAULT, true, true);
        assertEquals(148_500, of(commercial, "creator"));
        assertEquals(44_550, of(commercial, "outlet"));
        assertEquals(59_400, of(commercial, "platform"));
    }

    @Test
    void aPartyPresentWithAZeroPercentShareStillGetsARowWithZero() {
        List<Share> shares = SettlementCalculator.split(1000, new Rule(2, 60, 40, 0, 0), true, true);
        assertEquals(0, of(shares, "outlet"));
        assertEquals(0, of(shares, "promoter"));
        assertTrue(has(shares, "outlet") && has(shares, "promoter"));
        assertEquals(400, of(shares, "platform"));
    }

    @Test
    void theSharesAlwaysAddUpToTheAmountForAnyAmountAndAnyValidRule() {
        Random random = new Random(20261003);
        for (int i = 0; i < 20_000; i++) {
            int a = random.nextInt(101);
            int b = random.nextInt(101 - a);
            int c = random.nextInt(101 - a - b);
            Rule rule = new Rule(1, a, b, c, 100 - a - b - c);
            long amount = i < 3000 ? i : random.nextInt(2_000_000_000);
            boolean promoter = random.nextBoolean();
            boolean outlet = random.nextBoolean();
            List<Share> shares = SettlementCalculator.split(amount, rule, promoter, outlet);
            assertEquals(amount, total(shares), "amount=" + amount + " rule=" + rule);
            assertTrue(shares.stream().allMatch(s -> s.amountFen() >= 0));
            assertEquals(2 + (promoter ? 1 : 0) + (outlet ? 1 : 0), shares.size());
        }
    }

    @Test
    void aLargeAmountDoesNotOverflow() {
        List<Share> shares = SettlementCalculator.split(Integer.MAX_VALUE, DEFAULT, true, true);
        assertEquals(Integer.MAX_VALUE, total(shares));
        assertEquals(1_073_741_823L, of(shares, "creator"));
    }

    @Test
    void aNegativeAmountIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> SettlementCalculator.split(-1, DEFAULT, true, true));
    }

    @Test
    void aRuleMustAddUpToOneHundred() {
        new Rule(1, 50, 20, 15, 15).validate();
        new Rule(2, 100, 0, 0, 0).validate();
        IllegalArgumentException low = assertThrows(IllegalArgumentException.class, () -> new Rule(2, 50, 20, 15, 14).validate());
        assertEquals("四项份额合计必须为 100（当前为 99）", low.getMessage());
        IllegalArgumentException high = assertThrows(IllegalArgumentException.class, () -> new Rule(2, 50, 20, 15, 16).validate());
        assertEquals("四项份额合计必须为 100（当前为 101）", high.getMessage());
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 101})
    void everyItemMustBeBetweenZeroAndOneHundredEvenIfTheSumIsOneHundred(int bad) {
        // 合计仍是 100，但有一项越界
        Rule negative = new Rule(2, bad, 100 - bad - 20, 10, 10);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, negative::validate);
        assertEquals("每一项份额必须在 0 到 100 之间", e.getMessage());
    }
}
