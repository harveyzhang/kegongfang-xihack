package org.dromara.kgf.ai.run;

import lombok.RequiredArgsConstructor;
import org.dromara.kgf.ai.domain.KgfAiRun;
import org.dromara.kgf.ai.mapper.KgfAiRunMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * 每次 AI 调用写一条运行记录，作为评测与证据的数据源。
 * 写入用独立的新事务（REQUIRES_NEW）：调用方事务回滚时，已经发生的调用（尤其失败记录）不会跟着丢。
 * tenantId 显式取当前线程的租户写入：即使外层处于 TenantHelper.ignore 范围（拦截器不再补租户列），记录也归对租户。
 */
@Service
@RequiredArgsConstructor
public class AiRunRecorder {

    static final int OUTPUT_REF_MAX = 500;
    static final int ERROR_MAX = 1000;
    static final String STATUS_SUCCESS = "SUCCESS";
    static final String STATUS_FAILED = "FAILED";

    private final KgfAiRunMapper mapper;
    private final AiTenantContext tenants;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public KgfAiRun success(AiRunContext ctx, String outputRef, long latencyMs,
                            Integer tokensIn, Integer tokensOut, BigDecimal costEst) {
        KgfAiRun run = base(ctx, latencyMs);
        run.setStatus(STATUS_SUCCESS);
        run.setOutputRef(truncate(outputRef, OUTPUT_REF_MAX));
        run.setTokensIn(tokensIn);
        run.setTokensOut(tokensOut);
        run.setCostEst(costEst);
        mapper.insert(run);
        return run;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public KgfAiRun failure(AiRunContext ctx, long latencyMs, String errorMsg) {
        KgfAiRun run = base(ctx, latencyMs);
        run.setStatus(STATUS_FAILED);
        run.setErrorMsg(truncate(errorMsg, ERROR_MAX));
        mapper.insert(run);
        return run;
    }

    private KgfAiRun base(AiRunContext ctx, long latencyMs) {
        KgfAiRun run = new KgfAiRun();
        String tenantId = tenants.currentTenantId();
        if (tenantId != null && !tenantId.isBlank()) {
            run.setTenantId(tenantId);
        }
        run.setScene(ctx.scene());
        run.setTplKey(ctx.tplKey());
        run.setTplVersion(ctx.tplVersion());
        run.setModel(ctx.model());
        run.setInputChars(ctx.inputChars());
        run.setLatencyMs(latencyMs);
        return run;
    }

    private static String truncate(String s, int max) {
        if (s == null || s.length() <= max) {
            return s;
        }
        // 最后一个保留的 char 若是高位代理项，说明截断点把一个代理对劈成两半，多退一个 char，避免留下孤立的代理项
        int end = Character.isHighSurrogate(s.charAt(max - 1)) ? max - 1 : max;
        return s.substring(0, end);
    }
}
