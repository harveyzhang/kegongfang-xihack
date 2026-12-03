package org.dromara.kgf.biz.support;

import org.dromara.kgf.biz.domain.KgfLesson;

import java.util.ArrayList;
import java.util.List;

/** 课程大纲文本：每课一行「第 n 课 标题：知识点；知识点」，交给分发文案与实训包教师指南的提示词。 */
public final class CourseOutline {

    private CourseOutline() {
    }

    /** lessons 为同一语言的课节，按 seq 排好；超过 maxChars 的部分截断。 */
    public static String of(List<KgfLesson> lessons, int maxChars) {
        StringBuilder sb = new StringBuilder();
        for (KgfLesson lesson : lessons) {
            sb.append("第 ").append(lesson.getSeq()).append(" 课 ").append(lesson.getTitle()).append("：");
            sb.append(String.join("；", keyPointTexts(lesson))).append('\n');
        }
        return Texts.truncate(sb.toString().strip(), maxChars);
    }

    /** 课节的知识点文本（去掉空白项）。 */
    public static List<String> keyPointTexts(KgfLesson lesson) {
        List<String> points = new ArrayList<>();
        CourseJson.readArray(lesson.getKeyPointsJson()).forEach(point -> {
            String text = point.path("text").asText("").strip();
            if (!text.isEmpty()) {
                points.add(text);
            }
        });
        return points;
    }
}
