package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import lombok.RequiredArgsConstructor;
import org.dromara.kgf.ai.domain.KgfAiRun;
import org.dromara.kgf.ai.mapper.KgfAiRunMapper;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.dromara.kgf.biz.domain.KgfOrder;
import org.dromara.kgf.biz.domain.vo.StatOverviewVo;
import org.dromara.kgf.biz.mapper.KgfClickEventMapper;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfKitClaimMapper;
import org.dromara.kgf.biz.mapper.KgfLessonMapper;
import org.dromara.kgf.biz.mapper.KgfOrderMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** 工作台指标：当前租户的课程数、已发布数、AI 调用数与估算费用、已覆盖的语种数，以及订单数、营收（分）、点击数与实训包领取数。 */
@Service
@RequiredArgsConstructor
public class KgfStatService {

    private final KgfCourseMapper courseMapper;
    private final KgfLessonMapper lessonMapper;
    private final KgfAiRunMapper aiRunMapper;
    private final KgfOrderMapper orderMapper;
    private final KgfClickEventMapper clickMapper;
    private final KgfKitClaimMapper claimMapper;

    public StatOverviewVo overview() {
        long courseCount = courseMapper.selectCount(new LambdaQueryWrapper<>());
        long publishedCount = courseMapper.selectCount(
            new LambdaQueryWrapper<KgfCourse>().eq(KgfCourse::getStatus, KgfCourse.PUBLISHED));
        long aiRunCount = aiRunMapper.selectCount(new LambdaQueryWrapper<KgfAiRun>()
            .in(KgfAiRun::getStatus, "SUCCESS", "FAILED"));
        return new StatOverviewVo(courseCount, publishedCount, aiRunCount, aiCostYuan(), langCount(),
            orderMapper.selectCount(new LambdaQueryWrapper<>()), revenueFen(), clickMapper.selectCount(new LambdaQueryWrapper<>()),
            claimMapper.selectCount(new LambdaQueryWrapper<>()));
    }

    /** 订单金额合计（整数分）。 */
    private long revenueFen() {
        List<Object> sums = orderMapper.selectObjs(new QueryWrapper<KgfOrder>().select("COALESCE(SUM(amount_fen), 0)"));
        Object sum = sums.isEmpty() ? null : sums.get(0);
        return sum == null ? 0 : new BigDecimal(sum.toString()).longValue();
    }

    /** 估算费用合计（元，4 位小数）。 */
    private double aiCostYuan() {
        // RESERVED 等额度占位不代表发生过供应商调用，不能计入调用次数或费用。
        List<Object> sums = aiRunMapper.selectObjs(new QueryWrapper<KgfAiRun>().select("COALESCE(SUM(cost_est), 0)")
            .in("status", "SUCCESS", "FAILED"));
        Object sum = sums.isEmpty() ? null : sums.get(0);
        if (sum == null) {
            return 0;
        }
        return new BigDecimal(sum.toString()).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }

    /** 已发布课程里出现的不同语言数。 */
    private int langCount() {
        List<Object> ids = courseMapper.selectObjs(new LambdaQueryWrapper<KgfCourse>()
            .select(KgfCourse::getId)
            .eq(KgfCourse::getStatus, KgfCourse.PUBLISHED));
        if (ids.isEmpty()) {
            return 0;
        }
        List<Object> langs = lessonMapper.selectObjs(new QueryWrapper<KgfLesson>()
            .select("DISTINCT lang")
            .in("course_id", ids));
        return langs.size();
    }
}
