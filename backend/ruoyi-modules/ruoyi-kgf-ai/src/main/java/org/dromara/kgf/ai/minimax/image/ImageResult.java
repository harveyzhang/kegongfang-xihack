package org.dromara.kgf.ai.minimax.image;

import java.util.List;

/**
 * 文生图结果：图片字节列表；blocked 为因内容安全未返回的张数。
 */
public record ImageResult(List<byte[]> images, int blocked) {
}
