package org.dromara.kgf.ai.provider;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "kgf.ai.providers")
public class AiProviderProperties {
    private String image = "minimax";
    private String video = "minimax";
}
