package org.dromara.kgf.biz.service;

import org.dromara.kgf.biz.config.KgfVoiceCloneProperties;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("dev")
class VoiceProfileAvailabilityTest {
    @Test void disabledFeatureNeverQueriesTheUnmigratedDatabase() {
        var props = new KgfVoiceCloneProperties();
        DataSource data = mock(DataSource.class);
        VoiceCloneAudioPreparer preparer = mock(VoiceCloneAudioPreparer.class);
        var result = new KgfVoiceProfileAvailability(props, data, preparer).capabilities();
        assertFalse(result.enabled()); assertFalse(result.available()); assertEquals("disabled", result.reasonCode());
        verifyNoInteractions(data, preparer);
    }

    @Test void databaseFailureIsReportedAsUnreadyWithoutReadingBusinessRows() throws SQLException {
        var props = new KgfVoiceCloneProperties(); props.setEnabled(true);
        DataSource data = mock(DataSource.class);
        when(data.getConnection()).thenThrow(new SQLException("unavailable"));
        var result = new KgfVoiceProfileAvailability(props, data, mock(VoiceCloneAudioPreparer.class)).capabilities();
        assertEquals("migration_required", result.reasonCode()); assertFalse(result.available());
    }

    @Test void missingDecoderIsSeparateFromMigrationReadiness() {
        var props = new KgfVoiceCloneProperties(); props.setEnabled(true);
        var service = spy(new KgfVoiceProfileAvailability(props, mock(DataSource.class), mock(VoiceCloneAudioPreparer.class)));
        doReturn(true).when(service).hasSchema();
        assertEquals("decoder_unavailable", service.capabilities().reasonCode());
    }

    @Test void schemaWithoutFileDeletionReceiptStaysUnavailable() throws SQLException {
        var legacy = List.of("id", "tenant_id", "owner_id", "asset_id", "asset_version", "consent_id", "request_id",
            "provider_file_id", "provider_voice_id", "clone_submitted", "provider_voice_deleted_at", "consent_evidence_hash",
            "lease_expires_at", "cleanup_status", "label", "provider", "status", "consent_policy_version",
            "external_consented_at", "job_id", "error_code", "error_message", "revoked_at", "create_dept", "create_by",
            "create_time", "update_by", "update_time");
        assertFalse(schema(legacy).hasSchema());
        var updated = new ArrayList<>(legacy); updated.add("provider_file_deleted_at");
        assertTrue(schema(updated).hasSchema());
    }

    private KgfVoiceProfileAvailability schema(List<String> names) throws SQLException {
        DataSource data = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        ResultSet columns = mock(ResultSet.class);
        when(data.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getColumns(null, null, "kgf_voice_profile", null)).thenReturn(columns);
        AtomicInteger current = new AtomicInteger(-1);
        when(columns.next()).thenAnswer(i -> current.incrementAndGet() < names.size());
        when(columns.getString("COLUMN_NAME")).thenAnswer(i -> names.get(current.get()));
        return new KgfVoiceProfileAvailability(new KgfVoiceCloneProperties(), data, mock(VoiceCloneAudioPreparer.class));
    }
}
