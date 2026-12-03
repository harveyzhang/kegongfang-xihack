package org.dromara.kgf.biz.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfLesson;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 存证内容的规范化 JSON：已发布中文版 {title, summary, version, lessons[{seq, title, script, keyPoints, quiz}]}，
 * 键按字典序排序、UTF-8、没有多余空白。同样的内容在任何时候、任何库（含 MySQL 会重排 JSON 列键序）里读出来，
 * 都得到逐字节相同的文本，所以 SHA-256 可以稳定复算。
 */
public final class CanonicalJson {

    /** 普通 ObjectMapper：默认紧凑输出，非 ASCII 字符按原样写出。 */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private CanonicalJson() {
    }

    public record LessonContent(int seq, String title, String script, JsonNode keyPoints, JsonNode quiz) {
    }

    public static String course(String title, String summary, int version, List<LessonContent> lessons) {
        Map<String, Object> root = new TreeMap<>();
        root.put("title", title == null ? "" : title);
        root.put("summary", summary == null ? "" : summary);
        root.put("version", version);
        List<Object> lessonList = new ArrayList<>();
        lessons.stream().sorted(Comparator.comparingInt(LessonContent::seq)).forEach(lesson -> {
            Map<String, Object> item = new TreeMap<>();
            item.put("seq", lesson.seq());
            item.put("title", lesson.title() == null ? "" : lesson.title());
            item.put("script", lesson.script() == null ? "" : lesson.script());
            item.put("keyPoints", canonical(lesson.keyPoints()));
            item.put("quiz", canonical(lesson.quiz()));
            lessonList.add(item);
        });
        root.put("lessons", lessonList);
        try {
            return MAPPER.writeValueAsString(root);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("存证内容无法序列化", e);
        }
    }

    /** 内容的 SHA-256（对规范化文本的 UTF-8 字节，小写十六进制）。 */
    public static String contentHash(String title, String summary, int version, List<LessonContent> lessons) {
        return LedgerCrypto.sha256Hex(course(title, summary, version, lessons));
    }

    /**
     * 已发布课程的内容哈希：课程标题 / 简介 / 版本加全部中文课节。发布存证与公开核验都走这一个方法，
     * 课节必须从库里读出来再传入，两边才是同一条读取路径。
     */
    public static String contentHash(KgfCourse course, List<KgfLesson> zhLessons) {
        List<LessonContent> lessons = zhLessons.stream()
            .map(l -> new LessonContent(l.getSeq(), l.getTitle(), l.getScript(),
                CourseJson.readOrNull(l.getKeyPointsJson()), CourseJson.readOrNull(l.getQuizJson())))
            .toList();
        return contentHash(course.getTitle(), course.getSummary(), course.getVersion() == null ? 0 : course.getVersion(),
            lessons);
    }

    /** JSON 树转成键有序的普通对象：对象 → TreeMap，数组 → List，其余取原值。 */
    static Object canonical(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isObject()) {
            Map<String, Object> sorted = new TreeMap<>();
            node.fields().forEachRemaining(entry -> sorted.put(entry.getKey(), canonical(entry.getValue())));
            return sorted;
        }
        if (node.isArray()) {
            List<Object> list = new ArrayList<>();
            node.forEach(item -> list.add(canonical(item)));
            return list;
        }
        if (node.isTextual()) {
            return node.asText();
        }
        if (node.isBoolean()) {
            return node.asBoolean();
        }
        return node.numberValue();
    }
}
