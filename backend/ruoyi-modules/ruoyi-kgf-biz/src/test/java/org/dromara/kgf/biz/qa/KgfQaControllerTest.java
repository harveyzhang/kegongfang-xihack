package org.dromara.kgf.biz.qa;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import static org.mockito.Mockito.*;

@Tag("dev")
class KgfQaControllerTest {
    @AfterEach void clearRequest() { RequestContextHolder.resetRequestAttributes(); }

    @Test void changingForwardedHeadersCannotChangeTheRealNetworkBucket() {
        var service = mock(KgfQaService.class);
        var controller = new KgfQaController(service);
        var session = new QaSessionStore(new KgfQaProperties()).create(1L, "zh", "tenant", "192.0.2.10");
        when(service.create(1L, "zh", "192.0.2.10")).thenReturn(session);
        for (String forged : new String[] {"198.51.100.20", "198.51.100.99"}) {
            var request = new MockHttpServletRequest();
            request.setRemoteAddr("192.0.2.10");
            request.addHeader("X-Forwarded-For", forged);
            request.addHeader("X-Real-IP", forged);
            request.addHeader("Forwarded", "for=" + forged);
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
            controller.session(1L, new KgfQaController.SessionBo("zh"));
        }
        verify(service, times(2)).create(1L, "zh", "192.0.2.10");
        verifyNoMoreInteractions(service);
    }
}
