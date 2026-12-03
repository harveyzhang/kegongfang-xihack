package org.dromara.kgf.ai.run;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 执行一次 AI 调用并写 Run 记录：成功记指标，失败记错误后原样抛出。
 * 计费单位约定：对话 tokensIn/tokensOut 为输入/输出 token；语音合成 tokensIn 为计费字符；
 * 语音识别 tokensIn 为音频秒数；图片、视频、音乐的 tokensOut 分别为张数、秒数、首数。
 * 每次调用恰好一条记录：指标算不出来（抛异常或返回 null）时按空指标记成功，已付费拿到的结果照常返回；
 * 记录写入失败只告警，不影响调用结果。
 * 调用之前先检查租户上下文（见 AiTenantContext）：没有租户就直接拒绝，不发起付费调用、不写记录。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiCallRunner {

    private final AiRunRecorder recorder;
    private final AiTenantContext tenants;

    public <T> T run(AiRunContext ctx, Supplier<T> call, Function<T, RunMetrics> metrics) {
        tenants.requireFor(ctx.scene());
        long start = System.nanoTime();
        T result;
        try {
            result = call.get();
        } catch (RuntimeException e) {
            record(() -> recorder.failure(ctx, elapsedMs(start), e.getMessage()));
            throw e;
        }
        RunMetrics m = metricsOf(result, metrics);
        record(() -> recorder.success(ctx, m.outputRef(), elapsedMs(start), m.tokensIn(), m.tokensOut(), m.costEst()));
        return result;
    }

    private static <T> RunMetrics metricsOf(T result, Function<T, RunMetrics> metrics) {
        try {
            RunMetrics m = metrics.apply(result);
            if (m != null) {
                return m;
            }
        } catch (RuntimeException e) {
            log.warn("AI Run 指标计算失败，按空指标记录: {}", e.getMessage());
        }
        return new RunMetrics(null, null, null, null);
    }

    private static void record(Runnable write) {
        try {
            write.run();
        } catch (RuntimeException e) {
            log.warn("AI Run 记录写入失败: {}", e.getMessage());
        }
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }
}
