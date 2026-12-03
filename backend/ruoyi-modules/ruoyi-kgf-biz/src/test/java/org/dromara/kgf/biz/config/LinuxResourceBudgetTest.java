package org.dromara.kgf.biz.config;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.biz.service.KgfPipelineRunner;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

@Tag("dev")
class LinuxResourceBudgetTest {
    @Test void serialPipelineQueuesThenRejectsInsteadOfRunningInRequestThread() throws Exception {
        var executor = new KgfBizConfig().kgfPipelineExecutor(1, 1, 1);
        var started = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        try {
            executor.execute(() -> {
                started.countDown();
                try { finish.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            });
            assertTrue(started.await(2, TimeUnit.SECONDS));
            executor.execute(() -> {});
            assertThrows(RejectedExecutionException.class, () -> executor.execute(() -> fail("Must not execute in request thread")));
            ServiceException busy = assertThrows(ServiceException.class, () -> new KgfPipelineRunner(executor).submit(() -> fail("Must not execute")));
            assertEquals(503, busy.getCode());
            assertEquals(1, executor.getPoolSize());
        } finally { finish.countDown(); executor.shutdownNow(); }
    }
    @Test void rejectsUnboundedOrInconsistentConfiguration() {
        var config = new KgfBizConfig();
        assertThrows(IllegalArgumentException.class, () -> config.kgfPipelineExecutor(0, 1, 4));
        assertThrows(IllegalArgumentException.class, () -> config.kgfPipelineExecutor(2, 1, 4));
        assertThrows(IllegalArgumentException.class, () -> config.kgfPipelineExecutor(1, 5, 4));
        assertThrows(IllegalArgumentException.class, () -> config.kgfPipelineExecutor(1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> config.kgfPipelineExecutor(1, 1, 10000));
    }
}
