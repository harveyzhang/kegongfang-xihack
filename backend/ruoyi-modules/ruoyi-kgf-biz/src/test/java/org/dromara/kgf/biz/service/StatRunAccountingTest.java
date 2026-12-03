package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.dromara.kgf.ai.domain.KgfAiRun;
import org.dromara.kgf.ai.mapper.KgfAiRunMapper;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.mapper.*;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@Tag("dev")
class StatRunAccountingTest {
    @BeforeAll
    static void tables() { MpTestSupport.initTables(KgfCourse.class, KgfAiRun.class); }

    @Test
    void quotaReservationsAreNotCountedAsRealCallsOrRealCallCosts() {
        KgfAiRunMapper runs = mock(KgfAiRunMapper.class);
        when(runs.selectCount(any())).thenAnswer(inv -> actualRunsOnly(inv.getArgument(0)) ? 2L : 3L);
        when(runs.selectObjs(any())).thenAnswer(inv -> List.of(actualRunsOnly(inv.getArgument(0)) ? "1.25" : "9.25"));
        KgfStatService service = new KgfStatService(mock(KgfCourseMapper.class), mock(KgfLessonMapper.class), runs,
            mock(KgfOrderMapper.class), mock(KgfClickEventMapper.class), mock(KgfKitClaimMapper.class));
        var stats = service.overview();
        assertEquals(2L, stats.aiRunCount());
        assertEquals(1.25, stats.aiCostYuan());
    }

    private static boolean actualRunsOnly(Wrapper<?> query) {
        String sql = query.getSqlSegment();
        if (!sql.contains("status IN")) return false;
        var wrapper = (com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) query;
        return wrapper.getParamNameValuePairs().containsValue("SUCCESS") && wrapper.getParamNameValuePairs().containsValue("FAILED");
    }
}
