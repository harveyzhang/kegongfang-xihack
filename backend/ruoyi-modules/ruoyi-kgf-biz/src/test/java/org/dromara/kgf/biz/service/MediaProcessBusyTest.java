package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

@Tag("dev")
class MediaProcessBusyTest {
    @Test void sharedProcessSlotContentionIsRetryableBusyNotCorruptInput() {
        var inspector = new KgfMediaInspector("unused", "unused", 3);
        var error = assertThrows(ServiceException.class, () -> inspector.run(List.of("sh", "-c", "exit 75")));
        assertTrue(error.getMessage().contains("繁忙"));
        assertEquals(503, error.getCode());
        assertTrue(error.getMessage().contains("重试"));
        assertFalse(error.getMessage().contains("损坏"));
    }
}
