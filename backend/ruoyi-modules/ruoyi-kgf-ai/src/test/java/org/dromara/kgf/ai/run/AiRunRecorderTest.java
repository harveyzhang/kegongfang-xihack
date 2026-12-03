package org.dromara.kgf.ai.run;

import org.dromara.kgf.ai.domain.KgfAiRun;
import org.dromara.kgf.ai.mapper.KgfAiRunMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

@Tag("dev")
class AiRunRecorderTest {

    /** 一个代理对（码点 U+1F600），占 2 个 char：高位代理项在前，低位代理项在后。 */
    private static final String EMOJI = "😀";

    private static AiRunRecorder recorderFor(KgfAiRunMapper mapper) {
        return new AiRunRecorder(mapper, AiTenantContext.fixed("A001"));
    }

    // scene 与 tplKey 取不同的值，才能发现两者被写反或写成同一个字段
    private final AiRunContext ctx = new AiRunContext("course.generate", "course.outline", 3, "MiniMax-M3", 100);

    @Test
    void failureTruncatesErrorAndMarksFailed() {
        KgfAiRunMapper mapper = mock(KgfAiRunMapper.class);
        KgfAiRun run = recorderFor(mapper).failure(ctx, 1234L, "x".repeat(1500));
        assertEquals("FAILED", run.getStatus());
        assertEquals(1000, run.getErrorMsg().length());
        assertEquals(1234L, run.getLatencyMs());
        assertCarriesContext(run);
        verify(mapper).insert(run);
    }

    @Test
    void successRecordsMetricsAndTruncatesOutputRef() {
        KgfAiRunMapper mapper = mock(KgfAiRunMapper.class);
        KgfAiRun run = recorderFor(mapper)
            .success(ctx, "y".repeat(600), 800L, 50, 120, new BigDecimal("0.0123"));
        assertEquals("SUCCESS", run.getStatus());
        assertEquals(500, run.getOutputRef().length());
        assertEquals(800L, run.getLatencyMs());
        assertEquals(50, run.getTokensIn());
        assertEquals(120, run.getTokensOut());
        assertEquals(new BigDecimal("0.0123"), run.getCostEst());
        assertCarriesContext(run);
        verify(mapper).insert(run);
    }

    @Test
    void outputRefTruncationDoesNotSplitSurrogatePair() {
        int max = AiRunRecorder.OUTPUT_REF_MAX;
        // 截断点落在代理对中间：多退一个 char，不留下孤立的高位代理项
        assertEquals("a".repeat(max - 1), outputRefOf("a".repeat(max - 1) + EMOJI));
        // 代理对完整落在截断点之前：保留
        assertEquals("a".repeat(max - 2) + EMOJI, outputRefOf("a".repeat(max - 2) + EMOJI + "b"));
        // 没有超长：原样
        assertEquals("a".repeat(max - 2) + EMOJI, outputRefOf("a".repeat(max - 2) + EMOJI));
    }

    @Test
    void errorTruncationDoesNotSplitSurrogatePair() {
        int max = AiRunRecorder.ERROR_MAX;
        assertEquals("e".repeat(max - 1), errorOf("e".repeat(max - 1) + EMOJI));
        assertEquals("e".repeat(max - 2) + EMOJI, errorOf("e".repeat(max - 2) + EMOJI + "b"));
        assertEquals("e".repeat(max - 2) + EMOJI, errorOf("e".repeat(max - 2) + EMOJI));
    }

    @Test
    void successAndFailureEachRunInTheirOwnNewTransaction() {
        // 失败记录必须在独立事务里提交，调用方事务回滚时才不会连失败记录一起丢掉
        KgfAiRunMapper mapper = mock(KgfAiRunMapper.class);
        RecordingTransactionManager tx = new RecordingTransactionManager();
        KgfAiRun failed;
        KgfAiRun succeeded;
        try (AnnotationConfigApplicationContext spring = new AnnotationConfigApplicationContext()) {
            spring.registerBean(KgfAiRunMapper.class, () -> mapper);
            spring.registerBean(AiTenantContext.class, () -> AiTenantContext.fixed("A001"));
            spring.registerBean(PlatformTransactionManager.class, () -> tx);
            spring.register(TransactionProxying.class, AiRunRecorder.class);
            spring.refresh();
            AiRunRecorder recorder = spring.getBean(AiRunRecorder.class);
            failed = recorder.failure(ctx, 1L, "boom");
            succeeded = recorder.success(ctx, "out", 2L, 3, 4, BigDecimal.ONE);
        }
        assertEquals(List.of(TransactionDefinition.PROPAGATION_REQUIRES_NEW, TransactionDefinition.PROPAGATION_REQUIRES_NEW),
            tx.propagations);
        assertEquals(2, tx.commits);
        assertEquals("FAILED", failed.getStatus());
        assertEquals("SUCCESS", succeeded.getStatus());
        verify(mapper).insert(failed);
        verify(mapper).insert(succeeded);
    }

    @Test
    void everyRowCarriesTheCurrentTenantExplicitly() {
        KgfAiRunMapper mapper = mock(KgfAiRunMapper.class);
        // 显式写 tenantId：即使外层处于 TenantHelper.ignore 范围（拦截器不再补租户列），记录也不会落到列默认值 000000
        AiRunRecorder tenantA = new AiRunRecorder(mapper, AiTenantContext.fixed("A001"));
        AiRunRecorder tenantB = new AiRunRecorder(mapper, AiTenantContext.fixed("B002"));
        assertEquals("A001", tenantA.success(ctx, "out", 1L, 1, 1, BigDecimal.ONE).getTenantId());
        assertEquals("A001", tenantA.failure(ctx, 1L, "boom").getTenantId());
        assertEquals("B002", tenantB.success(ctx, "out", 1L, 1, 1, BigDecimal.ONE).getTenantId());
    }

    @Test
    void withoutATenantTheRowKeepsTheColumnDefaultInsteadOfAWrongOne() {
        // 租户功能关闭：不设 tenantId（交给列默认值）；启用时调用方 AiCallRunner 已在调用前拒绝没有租户的情况
        KgfAiRunMapper mapper = mock(KgfAiRunMapper.class);
        assertEquals(null, new AiRunRecorder(mapper, AiTenantContext.disabled()).success(ctx, "o", 1L, 1, 1, BigDecimal.ONE).getTenantId());
    }

    private void assertCarriesContext(KgfAiRun run) {
        assertEquals("course.generate", run.getScene());
        assertEquals("course.outline", run.getTplKey());
        assertEquals(3, run.getTplVersion());
        assertEquals("MiniMax-M3", run.getModel());
        assertEquals(100, run.getInputChars());
    }

    private String outputRefOf(String outputRef) {
        return recorderFor(mock(KgfAiRunMapper.class)).success(ctx, outputRef, 1L, null, null, null).getOutputRef();
    }

    private String errorOf(String errorMsg) {
        return recorderFor(mock(KgfAiRunMapper.class)).failure(ctx, 1L, errorMsg).getErrorMsg();
    }

    /** 只开启 @Transactional 代理，不连数据库。 */
    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class TransactionProxying {
    }

    private static final class RecordingTransactionManager implements PlatformTransactionManager {

        private final List<Integer> propagations = new ArrayList<>();
        private int commits;

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            propagations.add(definition.getPropagationBehavior());
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {
            commits++;
        }

        @Override
        public void rollback(TransactionStatus status) {
        }
    }
}
