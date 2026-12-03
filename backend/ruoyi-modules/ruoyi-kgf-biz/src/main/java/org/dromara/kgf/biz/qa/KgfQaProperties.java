package org.dromara.kgf.biz.qa;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import java.math.BigDecimal;

@Data
@Component
@ConfigurationProperties(prefix = "kgf.qa")
public class KgfQaProperties {
    /** 需要运营方单独配置后开启；默认不会发起任何问答供应商调用。 */
    private boolean enabled = false;
    private BigDecimal sessionBudgetYuan = new BigDecimal("0.50");
    private int maxSessions = 200;
    private int maxConcurrent = 3;
}
