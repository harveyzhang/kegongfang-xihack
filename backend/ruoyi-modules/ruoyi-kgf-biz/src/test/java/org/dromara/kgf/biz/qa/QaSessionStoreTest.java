package org.dromara.kgf.biz.qa;

import org.dromara.common.core.exception.ServiceException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Clock;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

@Tag("dev")
class QaSessionStoreTest {
    @Test void totalCapacityAndExpirationAreServerControlled() {
        var props = new KgfQaProperties(); props.setMaxSessions(1);
        var clock = mock(Clock.class); when(clock.millis()).thenReturn(1_000L);
        var store = new QaSessionStore(props, clock);
        var session = store.create(1L, "zh", "tenant", "ip1");
        assertThrows(ServiceException.class, () -> store.create(1L, "zh", "tenant", "ip2"));
        when(clock.millis()).thenReturn(1_000L + 30 * 60_000L);
        assertThrows(ServiceException.class, () -> store.require(session.id, 1L, "ip1"));
        assertNotNull(store.create(1L, "zh", "tenant", "ip2"));
    }
    @Test void bindsCourseAndNetworkAndBoundsFreshSessions() {
        var store = new QaSessionStore(new KgfQaProperties());
        var session = store.create(1L, "zh", "t1", "ip1");
        assertSame(session, store.require(session.id, 1L, "ip1"));
        assertThrows(ServiceException.class, () -> store.require(session.id, 2L, "ip1"));
        assertThrows(ServiceException.class, () -> store.require(session.id, 1L, "ip2"));
        store.create(1L, "zh", "t1", "ip1"); store.create(1L, "zh", "t1", "ip1");
        assertThrows(ServiceException.class, () -> store.create(1L, "zh", "t1", "ip1"));
    }
    @Test void budgetIsNotRefundedAndParallelWorkIsBounded() {
        var props = new KgfQaProperties(); props.setMaxConcurrent(1);
        var store = new QaSessionStore(props); var session = store.create(1L, "zh", "t1", "ip");
        try (var lease = store.reserve(session, "ask", new BigDecimal("0.40"))) {
            assertThrows(ServiceException.class, () -> store.reserve(session, "speech", new BigDecimal("0.01")));
        }
        assertThrows(ServiceException.class, () -> store.reserve(session, "ask", new BigDecimal("0.11")));
    }
    @Test void sixPerMinuteLimitAppliesAcrossSessionsAndSpeechCannotAcceptArbitraryText() {
        var store = new QaSessionStore(new KgfQaProperties());
        var first = store.create(1L, "zh", "t1", "ip"); var second = store.create(1L, "zh", "t1", "ip");
        for (int i = 0; i < 6; i++) { store.reserve(first, "ask", new BigDecimal("0.01")).close(); }
        assertThrows(ServiceException.class, () -> store.reserve(second, "ask", new BigDecimal("0.01")));
        assertThrows(ServiceException.class, () -> store.speechSegment(first, "arbitrary text"));
        String segment = store.storeSegment(first, "已生成回答");
        assertEquals("已生成回答", store.speechSegment(first, segment));
        store.speechSegment(first, segment);
        assertThrows(ServiceException.class, () -> store.speechSegment(first, segment));
    }
}
