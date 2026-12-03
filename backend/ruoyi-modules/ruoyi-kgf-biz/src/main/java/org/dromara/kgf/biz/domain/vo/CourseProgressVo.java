package org.dromara.kgf.biz.domain.vo;

/** 生成 / 发布进度（前端每 2 秒轮询）。 */
public record CourseProgressVo(String status, String step, String errorMsg) {
}
