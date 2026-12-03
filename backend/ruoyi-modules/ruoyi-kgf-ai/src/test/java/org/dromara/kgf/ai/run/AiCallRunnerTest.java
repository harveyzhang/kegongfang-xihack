package org.dromara.kgf.ai.run;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.dromara.kgf.ai.minimax.AiApiException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@Tag("dev")
class AiCallRunnerTest {

    private final AiRunContext ctx = new AiRunContext("test.scene", null, null, "MiniMax-M3", 10);

    private static AiCallRunner runnerFor(AiRunRecorder recorder) {
        return new AiCallRunner(recorder, AiTenantContext.fixed("000000"));
    }

    @Test
    void successRecordsMetricsAndReturnsResult() {
        AiRunRecorder recorder = mock(AiRunRecorder.class);
        String out = runnerFor(recorder).run(ctx, () -> "hello",
            r -> new RunMetrics(r, 3, 5, new BigDecimal("0.0100")));
        assertEquals("hello", out);
        verify(recorder).success(eq(ctx), eq("hello"), anyLong(), eq(3), eq(5), eq(new BigDecimal("0.0100")));
        verifyNoMoreInteractions(recorder);
    }

    @Test
    void failureRecordsErrorAndRethrowsSameException() {
        AiRunRecorder recorder = mock(AiRunRecorder.class);
        AiApiException boom = new AiApiException("1008", 200, "余额不足", null, false);
        AiApiException thrown = assertThrows(AiApiException.class,
            () -> runnerFor(recorder).run(ctx, () -> {
                throw boom;
            }, r -> null));
        assertSame(boom, thrown);
        verify(recorder).failure(eq(ctx), anyLong(), contains("1008"));
        verifyNoMoreInteractions(recorder);
    }

    @Test
    void recorderErrorDoesNotMaskResult() {
        AiRunRecorder recorder = mock(AiRunRecorder.class);
        when(recorder.success(any(), any(), anyLong(), any(), any(), any())).thenThrow(new IllegalStateException("db down"));
        String out = runnerFor(recorder).run(ctx, () -> "ok", r -> new RunMetrics(r, 0, 0, BigDecimal.ZERO));
        assertEquals("ok", out);
    }

    @Test
    void metricsFailureStillRecordsOneSuccessRowAndReturnsResult() {
        AiRunRecorder recorder = mock(AiRunRecorder.class);
        try (CapturedLog log = new CapturedLog()) {
            String out = runnerFor(recorder).run(ctx, () -> "paid", r -> {
                throw new IllegalStateException("bad metrics");
            });
            assertEquals("paid", out);
            assertEquals(List.of("WARN AI Run 指标计算失败，按空指标记录: bad metrics"), log.lines());
        }
        verify(recorder).success(eq(ctx), isNull(), anyLong(), isNull(), isNull(), isNull());
        verifyNoMoreInteractions(recorder);
    }

    @Test
    void nullMetricsStillRecordsOneSuccessRowAndReturnsResult() {
        AiRunRecorder recorder = mock(AiRunRecorder.class);
        String out = runnerFor(recorder).run(ctx, () -> "paid", r -> null);
        assertEquals("paid", out);
        verify(recorder).success(eq(ctx), isNull(), anyLong(), isNull(), isNull(), isNull());
        verifyNoMoreInteractions(recorder);
    }

    @Test
    void refusesWithoutTenantContextBeforeTheCallAndWritesNoRow() {
        AiRunRecorder recorder = mock(AiRunRecorder.class);
        AtomicInteger calls = new AtomicInteger();
        for (AiTenantContext noTenant : List.of(AiTenantContext.fixed(null), AiTenantContext.fixed(""), AiTenantContext.fixed("  "))) {
            IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new AiCallRunner(recorder, noTenant).run(ctx, () -> {
                    calls.incrementAndGet();
                    return "paid";
                }, r -> new RunMetrics(r, 1, 1, BigDecimal.ONE)));
            assertEquals("AI 调用缺少租户上下文：test.scene（异步线程请用 TenantHelper.dynamic 带上租户，平台任务显式传 000000）", e.getMessage());
        }
        assertEquals(0, calls.get(), "没有租户时不能发起付费调用");
        verifyNoInteractions(recorder);
    }

    @Test
    void runsWithAnExplicitTenantAndWithTenancyDisabled() {
        AiRunRecorder recorder = mock(AiRunRecorder.class);
        assertEquals("a", new AiCallRunner(recorder, AiTenantContext.fixed("A001")).run(ctx, () -> "a", r -> null));
        // 租户功能关闭（没有多租户的部署）：不要求租户上下文
        assertEquals("b", new AiCallRunner(recorder, AiTenantContext.disabled()).run(ctx, () -> "b", r -> null));
        verify(recorder, times(2)).success(eq(ctx), isNull(), anyLong(), isNull(), isNull(), isNull());
    }

    /** 接住 AiCallRunner 的日志：被测的 WARN 既要断言内容，也不该污染控制台。 */
    private static final class CapturedLog implements AutoCloseable {

        private final Logger logger = (Logger) LoggerFactory.getLogger(AiCallRunner.class);
        private final ListAppender<ILoggingEvent> events = new ListAppender<>();

        CapturedLog() {
            events.start();
            logger.addAppender(events);
            logger.setAdditive(false);
        }

        List<String> lines() {
            return events.list.stream().map(e -> e.getLevel() + " " + e.getFormattedMessage()).toList();
        }

        @Override
        public void close() {
            logger.detachAppender(events);
            logger.setAdditive(true);
        }
    }
}
