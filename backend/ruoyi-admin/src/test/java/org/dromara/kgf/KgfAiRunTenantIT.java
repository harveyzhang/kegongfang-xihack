package org.dromara.kgf;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.ai.domain.KgfAiRun;
import org.dromara.kgf.ai.mapper.KgfAiRunMapper;
import org.dromara.kgf.ai.run.AiCallRunner;
import org.dromara.kgf.ai.run.AiRunContext;
import org.dromara.kgf.ai.run.RunMetrics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * AI 运行记录的租户归属（连真实库，不调用任何 AI 接口）：A 租户下写入的记录 B 租户看不到；
 * 即使外层处于 TenantHelper.ignore 范围（拦截器不再补租户列），记录也归写入时的租户；没有租户上下文的调用在付费之前被拒绝。
 * 只在 KGF_DB_IT=true 时运行（需要本机 MySQL 与 Redis 在线）。
 */
@SpringBootTest
@Tag("dev")
@EnabledIfEnvironmentVariable(named = "KGF_DB_IT", matches = "true")
class KgfAiRunTenantIT {

    private static final String SCENE = "it.tenant";
    private static final String TENANT_A = "IT_A";
    private static final String TENANT_B = "IT_B";

    private final AiRunContext ctx = new AiRunContext(SCENE, null, null, "stub", 1);

    @Autowired
    private AiCallRunner runner;
    @Autowired
    private KgfAiRunMapper mapper;

    @AfterEach
    void cleanUp() {
        TenantHelper.ignore(() -> mapper.delete(Wrappers.<KgfAiRun>lambdaQuery().eq(KgfAiRun::getScene, SCENE)));
    }

    private void callAs(String tenantId, boolean ignoreScope) {
        Runnable call = () -> runner.run(ctx, () -> "ok", r -> new RunMetrics("out", 1, 1, BigDecimal.ONE));
        TenantHelper.dynamic(tenantId, () -> {
            if (ignoreScope) {
                TenantHelper.ignore(call);
            } else {
                call.run();
            }
        });
    }

    private long countAs(String tenantId) {
        return TenantHelper.dynamic(tenantId, () -> mapper.selectCount(Wrappers.<KgfAiRun>lambdaQuery().eq(KgfAiRun::getScene, SCENE)));
    }

    @Test
    void aRunWrittenUnderTenantAIsInvisibleToTenantB() {
        callAs(TENANT_A, false);
        assertEquals(1, countAs(TENANT_A));
        assertEquals(0, countAs(TENANT_B));
    }

    @Test
    void anInsertInsideAnIgnoreScopeStillCarriesTheTenant() {
        callAs(TENANT_B, true);
        List<KgfAiRun> rows = TenantHelper.ignore(() -> mapper.selectList(Wrappers.<KgfAiRun>lambdaQuery().eq(KgfAiRun::getScene, SCENE)));
        assertEquals(1, rows.size());
        assertEquals(TENANT_B, rows.get(0).getTenantId(), "不能落到列默认值 000000");
        assertEquals(0, countAs(TENANT_A));
    }

    @Test
    void aCallWithoutATenantContextIsRefusedAndWritesNothing() {
        assertThrows(IllegalStateException.class,
            () -> runner.run(ctx, () -> "must not run", r -> new RunMetrics("out", 1, 1, BigDecimal.ONE)));
        long rows = TenantHelper.ignore(() -> mapper.selectCount(Wrappers.<KgfAiRun>lambdaQuery().eq(KgfAiRun::getScene, SCENE)));
        assertEquals(0, rows);
    }
}
