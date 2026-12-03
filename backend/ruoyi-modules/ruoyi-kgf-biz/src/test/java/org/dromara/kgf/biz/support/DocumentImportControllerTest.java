package org.dromara.kgf.biz.support;

import org.dromara.kgf.biz.controller.KgfCourseController;
import org.dromara.kgf.biz.service.KgfCourseService;
import org.dromara.kgf.biz.service.KgfCourseLifecycle;
import org.dromara.common.core.exception.ServiceException;
import org.springframework.mock.web.MockMultipartFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("dev")
class DocumentImportControllerTest {
    private final KgfCourseService service = mock(KgfCourseService.class);
    private final KgfCourseController controller = new KgfCourseController(service, mock(KgfCourseLifecycle.class));

    @Test void previewNeverCreatesOrGeneratesCourse() throws Exception {
        var file = new MockMultipartFile("file", "notes.md", "text/markdown", "Coffee\n\nLesson".getBytes());
        var response = controller.sourcePreview(file).getData();
        assertEquals("Coffee\n\nLesson", response.text());
        assertEquals(response.text().length(), response.characters());
        verifyNoInteractions(service);
    }

    @Test void invalidDocumentCannotReachPaidGeneration() {
        var file = new MockMultipartFile("file", "broken.pdf", "application/pdf", "bad file".getBytes());
        assertThrows(ServiceException.class, () -> controller.generate(file, null, "title", null, null));
        verifyNoInteractions(service);
    }
}
