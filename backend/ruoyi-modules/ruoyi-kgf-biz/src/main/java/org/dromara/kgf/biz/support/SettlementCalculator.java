package org.dromara.kgf.biz.support;

import java.util.ArrayList;
import java.util.List;

/**
 * 四方分账（纯逻辑，金额一律是整数「分」）。
 * <ul>
 *   <li>按订单当时生效的规则；订单无达人则达人份额并入平台，无网点则网点份额并入平台；</li>
 *   <li>非平台方（创作者、网点、达人）各取 floor(总额 × 百分比 / 100)；</li>
 *   <li>平台 = 总额 − 其余各方之和：向下取整的零头与缺位方的份额都归平台，所以各方之和恒等于总额。</li>
 * </ul>
 * 规则保存时四项合计必须为 100（{@link Rule#validate()}）。
 */
public final class SettlementCalculator {

    public static final String CREATOR = "creator";
    public static final String PLATFORM = "platform";
    public static final String OUTLET = "outlet";
    public static final String PROMOTER = "promoter";

    private SettlementCalculator() {
    }

    /** 一版分润规则：四项百分比（整数）。platformPct 只参与「合计 100」的校验，平台实际所得按余数计算。 */
    public record Rule(int version, int creatorPct, int platformPct, int outletPct, int promoterPct) {

        public int total() {
            return creatorPct + platformPct + outletPct + promoterPct;
        }

        /** 每项在 0–100 之内，且四项合计为 100；否则抛 IllegalArgumentException（消息可直接展示给用户）。 */
        public void validate() {
            for (int pct : new int[]{creatorPct, platformPct, outletPct, promoterPct}) {
                if (pct < 0 || pct > 100) {
                    throw new IllegalArgumentException("每一项份额必须在 0 到 100 之间");
                }
            }
            if (total() != 100) {
                throw new IllegalArgumentException("四项份额合计必须为 100（当前为 " + total() + "）");
            }
        }
    }

    /** 一方的所得。 */
    public record Share(String partyType, long amountFen) {
    }

    /**
     * 拆分订单金额。返回顺序固定：创作者、平台，随后是有的网点、有的达人；缺位的一方不出现（它的份额已在平台里）。
     * amountFen 不能为负。
     */
    public static List<Share> split(long amountFen, Rule rule, boolean hasPromoter, boolean hasOutlet) {
        if (amountFen < 0) {
            throw new IllegalArgumentException("订单金额不能为负");
        }
        long creator = floorShare(amountFen, rule.creatorPct());
        long outlet = hasOutlet ? floorShare(amountFen, rule.outletPct()) : 0;
        long promoter = hasPromoter ? floorShare(amountFen, rule.promoterPct()) : 0;
        long platform = amountFen - creator - outlet - promoter;

        List<Share> shares = new ArrayList<>();
        shares.add(new Share(CREATOR, creator));
        shares.add(new Share(PLATFORM, platform));
        if (hasOutlet) {
            shares.add(new Share(OUTLET, outlet));
        }
        if (hasPromoter) {
            shares.add(new Share(PROMOTER, promoter));
        }
        return shares;
    }

    private static long floorShare(long amountFen, int pct) {
        return amountFen * pct / 100;
    }
}
