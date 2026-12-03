package org.dromara.kgf.biz.config;

import lombok.Data;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 订单与分发的演示规则，前缀 kgf.order：授权价 = 课程价 × 倍数（机构授权 10、商用授权 30）；
 * 点击事件的 IP 与 UA 只存加盐哈希，盐可经环境变量 KGF_TRACK_SALT 覆盖。
 */
@Data
@ConfigurationProperties(prefix = "kgf.order")
public class KgfOrderProperties {

    private int orgLicenseMultiplier = 10;
    private int commercialLicenseMultiplier = 30;
    @ToString.Exclude
    private String trackSalt = "kgf-demo-track-salt";
}
