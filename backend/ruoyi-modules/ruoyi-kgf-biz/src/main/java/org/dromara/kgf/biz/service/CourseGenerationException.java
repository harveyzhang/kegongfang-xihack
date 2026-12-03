package org.dromara.kgf.biz.service;

/** 课程生成失败：模型输出经 1 次修复后仍不符合结构要求。 */
public class CourseGenerationException extends RuntimeException {

    public CourseGenerationException(String message) {
        super(message);
    }
}
