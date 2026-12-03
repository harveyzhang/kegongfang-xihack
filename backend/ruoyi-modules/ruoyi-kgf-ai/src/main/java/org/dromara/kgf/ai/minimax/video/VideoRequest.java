package org.dromara.kgf.ai.minimax.video;

/**
 * 海螺视频请求。firstFrame 为空时为文生视频，否则为图生视频（首帧）；durationSeconds 取 6 或 10（768P）。
 */
public record VideoRequest(String prompt, byte[] firstFrame, String firstFrameMime, int durationSeconds) {

    public static VideoRequest text(String prompt, int durationSeconds) {
        return new VideoRequest(prompt, null, null, durationSeconds);
    }

    public static VideoRequest fromImage(String prompt, byte[] image, String mime, int durationSeconds) {
        return new VideoRequest(prompt, image, mime, durationSeconds);
    }
}
