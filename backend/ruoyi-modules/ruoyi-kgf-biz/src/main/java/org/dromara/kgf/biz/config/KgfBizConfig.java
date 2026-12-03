package org.dromara.kgf.biz.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** 课工坊业务配置：存证密钥与订单规则属性、课程管线专用线程池。 */
@Configuration
@EnableConfigurationProperties({KgfLedgerProperties.class, KgfOrderProperties.class})
public class KgfBizConfig {

    /**
     * 课程管线专用线程池，默认核心 2、最大 4；低内存 profile 可设为串行，队列满时拒绝请求。
     * 任务内部自行用 TenantHelper.dynamic 带租户上下文。
     */
    @Bean(name = "kgfPipelineExecutor", destroyMethod = "shutdown")
    public ThreadPoolExecutor kgfPipelineExecutor(
        @Value("${kgf.pipeline.core-threads:2}") int core,
        @Value("${kgf.pipeline.max-threads:4}") int maximum,
        @Value("${kgf.pipeline.queue-capacity:8}") int capacity) {
        if (core < 1 || maximum < core || maximum > 4 || capacity < 1 || capacity > 8) {
            throw new IllegalArgumentException("课程管线线程数须为 1–4，队列容量须为 1–8");
        }
        AtomicInteger counter = new AtomicInteger();
        return new ThreadPoolExecutor(core, maximum, 60, TimeUnit.SECONDS, new LinkedBlockingQueue<>(capacity),
            runnable -> new Thread(runnable, "kgf-pipeline-" + counter.incrementAndGet()),
            new ThreadPoolExecutor.AbortPolicy());
    }
}
