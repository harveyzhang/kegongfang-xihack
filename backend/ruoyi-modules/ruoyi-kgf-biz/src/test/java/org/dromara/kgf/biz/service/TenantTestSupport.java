package org.dromara.kgf.biz.service;

import org.dromara.common.core.utils.SpringUtils;
import org.springframework.context.support.GenericApplicationContext;

/**
 * 单元测试里没有 Spring 容器，而 TenantHelper.dynamic 要读配置 tenant.enable。
 * 这里给 SpringUtils 一个空容器：tenant.enable 未配置即「租户功能关闭」，dynamic / ignore 只执行回调、不碰数据库。
 */
final class TenantTestSupport {

    private static boolean initialized;

    private TenantTestSupport() {
    }

    static synchronized void withoutTenancy() {
        if (initialized) {
            return;
        }
        GenericApplicationContext context = new GenericApplicationContext();
        context.refresh();
        new SpringUtils().setApplicationContext(context);
        initialized = true;
    }
}
