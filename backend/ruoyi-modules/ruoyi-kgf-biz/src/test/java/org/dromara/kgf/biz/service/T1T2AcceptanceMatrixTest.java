package org.dromara.kgf.biz.service;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T1/T2 acceptance contract: executable tenant/owner isolation plus a reviewed
 * manifest for the runtime-only gates that unit tests cannot prove.
 */
@Tag("dev")
class T1T2AcceptanceMatrixTest {

    @Test
    void tenantAndOwnerMatrixFailsClosed() {
        assertAll(
            () -> assertFalse(KgfMediaAssetService.courseAccessAllowed("tenant-a", 10L, "tenant-b", 10L)),
            () -> assertFalse(KgfMediaAssetService.courseAccessAllowed("tenant-a", 10L, "tenant-a", 11L)),
            () -> assertFalse(KgfMediaAssetService.courseAccessAllowed(null, 10L, "tenant-a", 10L)),
            () -> assertTrue(KgfMediaAssetService.courseAccessAllowed("tenant-a", 10L, "tenant-a", 10L))
        );
    }

    @Test
    void acceptanceManifestDeclaresAutomatedAndManualEvidenceBoundaries() throws IOException {
        String manifest;
        try (InputStream input = getClass().getResourceAsStream("/acceptance/t1-t2-scenarios.md")) {
            if (input == null) {
                throw new AssertionError("missing acceptance manifest");
            }
            manifest = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertAll(
            () -> assertTrue(manifest.contains("T1-01")),
            () -> assertTrue(manifest.contains("T1-02")),
            () -> assertTrue(manifest.contains("T1-03")),
            () -> assertTrue(manifest.contains("T1-04")),
            () -> assertTrue(manifest.contains("T2-01")),
            () -> assertTrue(manifest.contains("manual")),
            () -> assertTrue(manifest.contains("不会执行数据库迁移")),
            () -> assertTrue(manifest.contains("不会调用真实供应商"))
        );
    }
}
