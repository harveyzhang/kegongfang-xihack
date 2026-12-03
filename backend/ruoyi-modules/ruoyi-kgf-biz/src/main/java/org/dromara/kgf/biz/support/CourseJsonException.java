package org.dromara.kgf.biz.support;

/** 模型输出的课程 JSON 不符合结构要求；消息是给模型看的修复说明（中文，可直接填进 course.repair 的 error）。 */
public class CourseJsonException extends RuntimeException {

    public CourseJsonException(String message) {
        super(message);
    }
}
