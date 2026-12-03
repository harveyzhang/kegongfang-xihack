package org.dromara.kgf.ai.config;

import org.dromara.kgf.ai.minimax.MiniMaxProperties;
import org.dromara.kgf.ai.openainext.OpenAiNextProperties;
import org.dromara.kgf.ai.provider.AiProviderProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 注册 kgf-ai 配置属性；传输层、执行器与客户端由组件扫描装配。
 */
@Configuration
@EnableConfigurationProperties({MiniMaxProperties.class, OpenAiNextProperties.class, AiProviderProperties.class})
public class KgfAiConfig {
}
