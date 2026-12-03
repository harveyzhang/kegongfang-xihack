package org.dromara.kgf.ai.minimax.image;

/**
 * 文生图请求。aspectRatio 取 1:1、16:9、4:3、3:2、2:3、3:4、9:16、21:9；count 1–9。
 */
public record ImageRequest(String prompt, String aspectRatio, int count) {

    public static ImageRequest of(String prompt, String aspectRatio) {
        return new ImageRequest(prompt, aspectRatio, 1);
    }
}
