package org.dromara.kgf.biz.support;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

@Tag("dev")
@ResourceLock("java.lang.System.properties")
class DocumentProcessBudgetTest {
    @Test void launcherIsOptionalAndPreservesArgumentsWithoutShellExpansion() {
        String previous = System.getProperty("kgf.document.launcher");
        try {
            System.clearProperty("kgf.document.launcher");
            var original = List.of("/java", "a file;$(no)");
            assertEquals(original, DocumentTextExtractor.workerCommand(original));
            System.setProperty("kgf.document.launcher", "/usr/local/bin/kgf-heavy");
            assertEquals(List.of("/usr/local/bin/kgf-heavy", "/java", "a file;$(no)"), DocumentTextExtractor.workerCommand(original));
        } finally {
            if (previous == null) System.clearProperty("kgf.document.launcher"); else System.setProperty("kgf.document.launcher", previous);
        }
    }
}
