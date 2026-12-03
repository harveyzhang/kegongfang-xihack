package org.dromara.kgf.biz.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 个人声音复刻默认关闭；开关不代替数据库迁移、授权和供应商账户验收。 */
@Data
@Component
@ConfigurationProperties(prefix = "kgf.voice-clone")
public class KgfVoiceCloneProperties {
    private boolean enabled = false;
    private int maxDailyCreations = 3;
    private int maxConcurrent = 1;

    public int dailyLimit() { return Math.max(1, Math.min(20, maxDailyCreations)); }
    public int concurrentLimit() { return Math.max(1, Math.min(2, maxConcurrent)); }
}
