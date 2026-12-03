package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Date;

/**
 * 服务启动后，把上次进程里没跑完的课程任务（generating / publishing）置为失败，避免界面一直转圈。
 * 发布阶段的失败可以直接重新发布，生成阶段的失败需要重新提交资料。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KgfCourseRecovery {

    static final String MESSAGE = "服务重启，任务被中断，请重试";

    private final KgfCourseMapper courseMapper;

    @EventListener(ApplicationReadyEvent.class)
    public void failInterruptedTasks() {
        try {
            Integer count = TenantHelper.ignore(() -> courseMapper.update(null, new LambdaUpdateWrapper<KgfCourse>()
                .in(KgfCourse::getStatus, KgfCourse.GENERATING, KgfCourse.PUBLISHING)
                .set(KgfCourse::getStatus, KgfCourse.FAILED)
                .set(KgfCourse::getErrorMsg, MESSAGE)
                .set(KgfCourse::getUpdateTime, new Date())));
            if (count != null && count > 0) {
                log.warn("启动恢复：{} 个未完成的课程任务已置为失败", count);
            }
        } catch (RuntimeException e) {
            log.warn("启动恢复未完成：{}", e.getMessage());
        }
    }
}
