package org.dromara.kgf.ai.minimax;

import java.util.Locale;

/**
 * MiniMax 能力分类；用于按能力选择 API Key（例如音乐使用 M Plan 订阅 Key）。
 */
public enum Capability {

    CHAT, SPEECH, ASR, IMAGE, VIDEO, MUSIC;

    /**
     * 配置键 kgf.ai.minimax.api-keys.&lt;key&gt; 中的 key，如 music。
     */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
