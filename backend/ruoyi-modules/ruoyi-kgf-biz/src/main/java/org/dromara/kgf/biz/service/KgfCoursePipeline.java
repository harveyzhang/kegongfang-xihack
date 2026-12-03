package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.dromara.kgf.biz.domain.KgfSourceDoc;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfLessonMapper;
import org.dromara.kgf.biz.mapper.KgfSourceDocMapper;
import org.dromara.kgf.biz.support.CourseStep;
import org.dromara.kgf.biz.support.DocParser;
import org.dromara.kgf.biz.support.Texts;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Date;
import java.util.List;

/**
 * 生成管线（在 kgfPipelineExecutor 线程里运行）：生成 → 评测 → 合规 → 待审核。
 * 每步先写 kgf_course.step；任何一步失败写 error_msg 并置 failed。
 * AI 调用都在事务之外；只有「写入课节与课程」这一步用一个短事务。
 * 解析（规整、切段、SHA-256）在创建课程时同步完成，见 KgfCourseService。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KgfCoursePipeline {

    private final KgfCourseMapper courseMapper;
    private final KgfSourceDocMapper docMapper;
    private final KgfLessonMapper lessonMapper;
    private final CourseGenerator generator;
    private final CourseEvaluator evaluator;
    private final ComplianceService compliance;
    private final TransactionTemplate tx;
    private final KgfMediaAssetService mediaAssets;

    /** 带租户上下文执行（管线线程里没有登录态）。 */
    public void run(Long courseId, String tenantId) {
        TenantHelper.dynamic(tenantId, () -> execute(courseId));
    }

    void execute(Long courseId) {
        String step = CourseStep.GENERATE;
        try {
            KgfCourse course = courseMapper.selectById(courseId);
            if (course == null) {
                log.warn("课程 {} 不存在，管线退出", courseId);
                return;
            }
            mediaAssets.requireReadyForStoredCourse(course);
            KgfSourceDoc doc = docMapper.selectById(course.getSourceDocId());
            List<String> paragraphs = DocParser.splitFullText(doc.getFullText());

            setStep(courseId, step);
            ObjectNode generated = generator.generate(doc.getTitle(), paragraphs);
            saveGenerated(course, generated);

            step = CourseStep.EVALUATE;
            setStep(courseId, step);
            ObjectNode eval = evaluator.evaluate(generated.get("lessons"), paragraphs);

            step = CourseStep.COMPLIANCE;
            setStep(courseId, step);
            ObjectNode check = compliance.check(generated.path("title").asText(), generated.path("summary").asText(),
                generated.get("lessons"), generated.get("cards"));

            boolean flagged = eval.path("flagged").asBoolean() || check.has("judgeError");
            courseMapper.update(null, new LambdaUpdateWrapper<KgfCourse>()
                .eq(KgfCourse::getId, courseId)
                .set(KgfCourse::getStatus, KgfCourse.REVIEW)
                .set(KgfCourse::getStep, CourseStep.REVIEW)
                .set(KgfCourse::getEvalJson, eval.toString())
                .set(KgfCourse::getComplianceJson, check.toString())
                .set(KgfCourse::getFlagged, flagged ? "1" : "0")
                .setSql("error_msg = NULL")
                .set(KgfCourse::getUpdateTime, new Date()));
        } catch (Throwable e) {
            log.error("课程 {} 生成管线失败（步骤 {}）", courseId, step, e);
            markFailed(courseId, step, e);
        }
    }

    /** 置为失败并写原因；本方法自身不抛异常。 */
    public void markFailed(Long courseId, String step, Throwable cause) {
        try {
            courseMapper.update(null, new LambdaUpdateWrapper<KgfCourse>()
                .eq(KgfCourse::getId, courseId)
                .set(KgfCourse::getStatus, KgfCourse.FAILED)
                .set(KgfCourse::getStep, step)
                .set(KgfCourse::getErrorMsg, Texts.errorMessage(cause))
                .set(KgfCourse::getUpdateTime, new Date()));
        } catch (RuntimeException e) {
            log.error("课程 {} 失败状态写入失败", courseId, e);
        }
    }

    private void setStep(Long courseId, String step) {
        courseMapper.update(null, new LambdaUpdateWrapper<KgfCourse>()
            .eq(KgfCourse::getId, courseId)
            .set(KgfCourse::getStep, step)
            .set(KgfCourse::getUpdateTime, new Date()));
    }

    /** 一个短事务：重建中文课节，并写课程标题、简介与知识卡片。 */
    private void saveGenerated(KgfCourse course, ObjectNode generated) {
        tx.executeWithoutResult(status -> {
            lessonMapper.delete(new LambdaQueryWrapper<KgfLesson>()
                .eq(KgfLesson::getCourseId, course.getId())
                .eq(KgfLesson::getLang, "zh"));
            for (JsonNode lesson : generated.get("lessons")) {
                KgfLesson row = new KgfLesson();
                row.setCourseId(course.getId());
                row.setLang("zh");
                row.setSeq(lesson.path("seq").asInt());
                row.setTitle(Texts.truncate(lesson.path("title").asText(), 200));
                row.setScript(lesson.path("script").asText());
                row.setKeyPointsJson(lesson.get("keyPoints").toString());
                row.setQuizJson(lesson.get("quiz").toString());
                row.setCreateBy(course.getCreateBy());
                row.setCreateDept(course.getCreateDept());
                lessonMapper.insert(row);
            }
            courseMapper.update(null, new LambdaUpdateWrapper<KgfCourse>()
                .eq(KgfCourse::getId, course.getId())
                .set(KgfCourse::getTitle, Texts.truncate(generated.path("title").asText(), 200))
                .set(KgfCourse::getSummary, Texts.truncate(generated.path("summary").asText(), 500))
                .set(KgfCourse::getCardsJson, generated.get("cards").toString())
                .set(KgfCourse::getUpdateTime, new Date()));
        });
    }
}
