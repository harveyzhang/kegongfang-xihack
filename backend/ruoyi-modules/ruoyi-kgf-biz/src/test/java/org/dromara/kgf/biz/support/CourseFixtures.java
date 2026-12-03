package org.dromara.kgf.biz.support;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;

/** 测试用的资料段落与合法课程 JSON（只在测试里用，不是任何真实资料）。 */
public final class CourseFixtures {

    /** 5 段资料，编号 P1–P5。 */
    public static final List<String> PARAGRAPHS = List.of(
        "开店前三十分钟，店员到岗打卡并换好工服，检查灯光空调是否正常，再打开收银系统并核对备用金。",
        "上岗时必须穿着统一工服，保持衣物干净平整，佩戴工牌，头发整洁，长发需要束起。",
        "营业期间每小时巡查一次，发现污渍或水渍立即清理，并在湿滑区域放置警示牌。",
        "收银员结账时要唱收唱付，先报应收金额，再确认收到的金额，找零时报出找零数额。",
        "关门后完成收银对账，核对营业额与系统记录一致，将现金存入保险柜并填写交接单。");

    public static final String[] ANCHORS = {"P1", "P2", "P3", "P4", "P5"};

    private CourseFixtures() {
    }

    /** 合法的课程对象：3 节课，每节 3 个知识点（文字取自对应段落，保证出处重合）与 2 道题，3 张卡片。 */
    public static ObjectNode course() {
        ObjectNode root = CourseJson.mapper().createObjectNode();
        root.put("title", "门店新员工上岗微课");
        root.put("summary", "从开店准备到收银对账，帮助新员工快速上手。");
        ArrayNode lessons = root.putArray("lessons");
        for (int i = 1; i <= 3; i++) {
            ObjectNode lesson = lessons.addObject();
            lesson.put("seq", i);
            lesson.put("title", "第" + i + "课 门店日常");
            lesson.put("script", "大家好，这一课我们学习门店日常操作。" + PARAGRAPHS.get(i - 1) + "继续学习下一课吧。");
            ArrayNode points = lesson.putArray("keyPoints");
            for (int k = 0; k < 3; k++) {
                ObjectNode point = points.addObject();
                point.put("text", PARAGRAPHS.get((i - 1 + k) % PARAGRAPHS.size()));
                point.putArray("anchors").add(ANCHORS[(i - 1 + k) % ANCHORS.length]);
            }
            ArrayNode quiz = lesson.putArray("quiz");
            for (int q = 0; q < 2; q++) {
                ObjectNode question = quiz.addObject();
                question.put("question", "第" + i + "课题目" + (q + 1) + "？");
                ArrayNode options = question.putArray("options");
                options.add("选项甲").add("选项乙").add("选项丙").add("选项丁");
                question.put("answer", q == 0 ? "A" : "C");
                question.putArray("anchors").add(ANCHORS[i - 1]);
            }
        }
        ArrayNode cards = root.putArray("cards");
        for (int i = 0; i < 3; i++) {
            ObjectNode card = cards.addObject();
            card.put("title", "卡片" + (i + 1));
            card.put("body", PARAGRAPHS.get(i));
            card.putArray("anchors").add(ANCHORS[i]);
        }
        return root;
    }

    public static String courseJson() {
        return course().toString();
    }
}
