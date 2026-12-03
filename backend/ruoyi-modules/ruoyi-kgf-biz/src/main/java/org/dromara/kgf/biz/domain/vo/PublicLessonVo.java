package org.dromara.kgf.biz.domain.vo;

import org.dromara.kgf.biz.support.SubtitleSplitter;

import java.util.List;

/** 公开页的课节：讲稿、语音地址、时长与字幕 [{text,startMs,endMs}]。 */
public record PublicLessonVo(Integer seq, String title, String script, String audioUrl, Integer durationMs,
                             List<SubtitleSplitter.Line> subtitles) {
}
