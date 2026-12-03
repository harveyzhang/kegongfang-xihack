package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;

/** 把课程管线任务交给专用线程池 kgfPipelineExecutor；队列满时向调用方报「系统繁忙」，不在请求线程里执行。 */
@Component
public class KgfPipelineRunner {

    private final ThreadPoolExecutor executor;

    public KgfPipelineRunner(@Qualifier("kgfPipelineExecutor") ThreadPoolExecutor executor) {
        this.executor = executor;
    }

    public void submit(Runnable task) {
        try {
            executor.execute(task);
        } catch (RejectedExecutionException e) {
            throw new ServiceException("系统繁忙，课程任务排队已满，请稍后再试", 503);
        }
    }
}
