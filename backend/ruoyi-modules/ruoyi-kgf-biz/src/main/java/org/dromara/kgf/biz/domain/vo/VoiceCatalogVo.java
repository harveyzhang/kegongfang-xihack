package org.dromara.kgf.biz.domain.vo;

import java.util.List;

/** MiniMax 动态音色目录；warning 非空时表示已回退到平台预置音色。 */
public record VoiceCatalogVo(List<VoiceVo> voices, String source, String warning) {
}
