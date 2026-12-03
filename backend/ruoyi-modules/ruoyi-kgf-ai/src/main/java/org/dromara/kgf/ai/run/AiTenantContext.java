package org.dromara.kgf.ai.run;

import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.tenant.helper.TenantHelper;
import org.springframework.stereotype.Component;

/**
 * 当前线程的租户上下文。AI 调用是付费的，必须带租户：没有租户上下文时，运行记录会落到列默认值（平台租户 000000），
 * 费用与证据被记错人，而且不会有任何报错。所以 AiCallRunner 在付费调用之前先问这里。
 * 异步线程要先用 TenantHelper.dynamic 带上租户，平台任务显式传 000000。
 */
@Component
public class AiTenantContext {

    /** 租户功能是否启用。 */
    public boolean enabled() {
        return TenantHelper.isEnable();
    }

    /** 当前租户（动态租户优先，其次登录用户所属租户）；没有则为 null 或空白。 */
    public String currentTenantId() {
        return TenantHelper.getTenantId();
    }

    /**
     * 付费调用之前的检查：租户功能启用而当前线程没有租户时抛 IllegalStateException；返回当前租户（租户功能关闭时为 null）。
     */
    public String requireFor(String scene) {
        if (!enabled()) {
            return null;
        }
        String tenantId = currentTenantId();
        if (StringUtils.isBlank(tenantId)) {
            throw new IllegalStateException("AI 调用缺少租户上下文：" + scene
                + "（异步线程请用 TenantHelper.dynamic 带上租户，平台任务显式传 000000）");
        }
        return tenantId;
    }

    /** 测试与无 Spring 环境：租户功能启用，当前租户固定为 tenantId（为 null 即「没有租户上下文」）。 */
    public static AiTenantContext fixed(String tenantId) {
        return new AiTenantContext() {
            @Override
            public boolean enabled() {
                return true;
            }

            @Override
            public String currentTenantId() {
                return tenantId;
            }
        };
    }

    /** 测试与无 Spring 环境：租户功能关闭。 */
    public static AiTenantContext disabled() {
        return new AiTenantContext() {
            @Override
            public boolean enabled() {
                return false;
            }

            @Override
            public String currentTenantId() {
                return null;
            }
        };
    }
}
