package org.dromara.kgf.biz.domain.vo;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * 课程详情（GET /kgf/course/{id}）。
 * course 内的 evalJson / complianceJson / cardsJson 是库里的 JSON 文本；cards / evalReport / compliance 是同一份数据解析后的对象，
 * 形状为 cards[{title,body,anchors}]、evalReport{coverage,quiz,notes}（百分制，无结果时为 null）、compliance{issues,available}。
 * lessons 的键固定为 zh / en / ja，未生成的语言为空数组。
 */
public record CourseDetailVo(CourseInfoVo course, JsonNode cards, JsonNode evalReport, JsonNode compliance,
                             SourceVo source, Map<String, List<LessonVo>> lessons, List<MediaVo> media,
                             List<AvatarVo> avatars, List<VoiceVo> voices, boolean publishBlocked) {

    /** 兼容旧调用方：旧版本详情没有声音列表。 */
    public CourseDetailVo(CourseInfoVo course, JsonNode cards, JsonNode evalReport, JsonNode compliance,
                          SourceVo source, Map<String, List<LessonVo>> lessons, List<MediaVo> media,
                          List<AvatarVo> avatars, boolean publishBlocked) {
        this(course, cards, evalReport, compliance, source, lessons, media, avatars, List.of(), publishBlocked);
    }

    /** 资料原文：段落编号 P1…Pn 与文本。 */
    public record SourceVo(String title, List<ParagraphVo> paragraphs) {
    }

    public record ParagraphVo(String no, String text) {
    }
}
