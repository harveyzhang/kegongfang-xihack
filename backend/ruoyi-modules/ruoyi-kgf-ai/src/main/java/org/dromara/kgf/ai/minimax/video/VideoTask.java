package org.dromara.kgf.ai.minimax.video;

/**
 * 视频任务状态（已归一）：status 取 queued / running / succeeded / failed；成功时 fileId 用于换取下载地址。
 */
public record VideoTask(String taskId, String status, String fileId, String errorMessage) {

    public boolean finished() {
        return "succeeded".equals(status) || "failed".equals(status);
    }

    public boolean succeeded() {
        return "succeeded".equals(status);
    }
}
