package org.dromara.kgf.biz.domain.vo;

import java.util.List;

/**
 * 数字人课程页数据（只来自已发布课程）。avatarUrl / audioUrl 是以 /kgf/public/media/ 开头的站内路径；
 * title / summary 随 lang 返回对应语言（无译文时回退中文）；langs 为已有课节的语言。
 */
public record PublicCourseVo(Long id, String title, String summary, Integer priceFen, String avatarUrl,
                             List<String> langs, List<PublicLessonVo> lessons, Long ledgerEntryId, String aiLabel,
                             String backgroundMusicUrl, double backgroundMusicVolume) {

    public PublicCourseVo(Long id, String title, String summary, Integer priceFen, String avatarUrl,
                          List<String> langs, List<PublicLessonVo> lessons, Long ledgerEntryId, String aiLabel) {
        this(id, title, summary, priceFen, avatarUrl, langs, lessons, ledgerEntryId, aiLabel, null, 0.2);
    }

    /** 页面固定角标文案。 */
    public static final String AI_LABEL = "AI 生成内容 · 虚拟形象";
}
