package org.dromara.kgf.biz.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.dromara.kgf.ai.support.JsonBlock;
import org.dromara.kgf.biz.domain.KgfLesson;

import java.util.ArrayList;
import java.util.List;

/**
 * 实训包内容（纯逻辑）：由课程的中文课节生成教案与练习，教师指南来自模型（模板 kit.guide）并在这里校验。
 * content_json 结构：{courseTitle, courseVersion, generatedAt, aiLabel, lessonPlans[], exercises[], teacherGuide{}}。
 */
public final class TrainingKitBuilder {

    public static final String AI_LABEL = "AI 生成内容 · 请教师审核后使用";
    static final int[] STEP_MINUTES = {5, 12, 10, 3};
    static final String[] STEP_PHASES = {"导入", "讲解", "练习", "总结"};
    private static final int MAX_TIPS = 10;
    private static final int MAX_LIST_ITEM = 400;
    private static final int MAX_TEXT = 600;

    private TrainingKitBuilder() {
    }

    /** 教师指南格式不合格（缺字段、为空）；消息可直接展示。 */
    public static final class GuideFormatException extends RuntimeException {

        public GuideFormatException(String message) {
            super(message);
        }
    }

    /** 每课一份教案：目标、要点、四个环节（导入 5 / 讲解 12 / 练习 10 / 总结 3 分钟，共 30 分钟）。 */
    public static ArrayNode lessonPlans(List<KgfLesson> lessons) {
        ArrayNode plans = CourseJson.mapper().createArrayNode();
        for (KgfLesson lesson : lessons) {
            List<String> points = CourseOutline.keyPointTexts(lesson);
            int questions = CourseJson.readArray(lesson.getQuizJson()).size();
            ObjectNode plan = plans.addObject();
            plan.put("seq", lesson.getSeq());
            plan.put("title", lesson.getTitle());
            int total = 0;
            for (int minutes : STEP_MINUTES) {
                total += minutes;
            }
            plan.put("durationMin", total);
            ArrayNode objectives = plan.putArray("objectives");
            points.stream().limit(5).forEach(point -> objectives.add("能够说清并做到：" + point));
            ArrayNode keyPoints = plan.putArray("keyPoints");
            points.forEach(keyPoints::add);
            ArrayNode steps = plan.putArray("steps");
            String[] activities = {
                "用一个门店里的真实场景引出本课主题「" + lesson.getTitle() + "」，请学员说说自己遇到过的情况。",
                "播放本课数字人讲解，按要点逐条讲解并暂停提问：" + String.join("；", points) + "。",
                "完成本课 " + questions + " 道测验题，并分组做一次情景演练（见练习部分）。",
                "回顾要点，抽查两名学员复述，布置一项课后实践任务。"};
            for (int i = 0; i < STEP_PHASES.length; i++) {
                ObjectNode step = steps.addObject();
                step.put("phase", STEP_PHASES[i]);
                step.put("minutes", STEP_MINUTES[i]);
                step.put("activity", activities[i]);
            }
        }
        return plans;
    }

    /** 练习：每课的测验题（带答案）加一项情景演练。 */
    public static ArrayNode exercises(List<KgfLesson> lessons) {
        ArrayNode exercises = CourseJson.mapper().createArrayNode();
        for (KgfLesson lesson : lessons) {
            int no = 0;
            for (JsonNode question : CourseJson.readArray(lesson.getQuizJson())) {
                ObjectNode item = exercises.addObject();
                item.put("lessonSeq", lesson.getSeq());
                item.put("no", ++no);
                item.put("type", "single_choice");
                item.put("question", question.path("question").asText(""));
                item.set("options", question.path("options").isArray() ? question.get("options") : CourseJson.mapper().createArrayNode());
                item.put("answer", question.path("answer").asText(""));
            }
            List<String> points = CourseOutline.keyPointTexts(lesson);
            String first = points.isEmpty() ? lesson.getTitle() : points.get(0);
            String second = points.size() > 1 ? points.get(1) : first;
            ObjectNode scenario = exercises.addObject();
            scenario.put("lessonSeq", lesson.getSeq());
            scenario.put("no", ++no);
            scenario.put("type", "scenario");
            scenario.put("task", "两人一组，一人扮演新员工、一人扮演店长，围绕「" + first + "」模拟一次真实的岗位场景，再互换角色；"
                + "教师按「" + second + "」逐条点评。");
        }
        return exercises;
    }

    /** 校验并规整模型给的教师指南：{overview, teachingTips[], commonMistakes[], assessment}，缺任何一项都算不合格。 */
    public static ObjectNode parseGuide(String modelOutput) {
        JsonNode root;
        try {
            root = CourseJson.mapper().readTree(JsonBlock.extractObject(modelOutput));
        } catch (Exception e) {
            throw new GuideFormatException("教师指南生成结果无法解析");
        }
        ObjectNode guide = CourseJson.mapper().createObjectNode();
        guide.put("overview", requiredText(root, "overview", "教学目标"));
        guide.set("teachingTips", requiredList(root, "teachingTips", "教学建议"));
        guide.set("commonMistakes", requiredList(root, "commonMistakes", "常见错误"));
        guide.put("assessment", requiredText(root, "assessment", "课堂检查方式"));
        return guide;
    }

    /** 组装实训包内容。 */
    public static ObjectNode assemble(String courseTitle, int courseVersion, String generatedAt, List<KgfLesson> lessons,
                                      ObjectNode teacherGuide) {
        ObjectNode content = CourseJson.mapper().createObjectNode();
        content.put("courseTitle", courseTitle);
        content.put("courseVersion", courseVersion);
        content.put("generatedAt", generatedAt);
        content.put("aiLabel", AI_LABEL);
        content.set("lessonPlans", lessonPlans(lessons));
        content.set("exercises", exercises(lessons));
        content.set("teacherGuide", teacherGuide);
        return content;
    }

    private static String requiredText(JsonNode root, String field, String label) {
        String text = root.path(field).asText("").strip();
        if (text.isEmpty()) {
            throw new GuideFormatException("教师指南缺少「" + label + "」");
        }
        return Texts.truncate(text, MAX_TEXT);
    }

    private static ArrayNode requiredList(JsonNode root, String field, String label) {
        ArrayNode list = CourseJson.mapper().createArrayNode();
        List<String> items = new ArrayList<>();
        for (JsonNode item : root.path(field)) {
            String text = item.asText("").strip();
            if (!text.isEmpty()) {
                items.add(Texts.truncate(text, MAX_LIST_ITEM));
            }
        }
        if (items.isEmpty()) {
            throw new GuideFormatException("教师指南缺少「" + label + "」");
        }
        items.stream().limit(MAX_TIPS).forEach(list::add);
        return list;
    }
}
