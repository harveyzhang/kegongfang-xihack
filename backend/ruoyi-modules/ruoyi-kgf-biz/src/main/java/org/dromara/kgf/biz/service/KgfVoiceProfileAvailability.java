package org.dromara.kgf.biz.service;

import lombok.RequiredArgsConstructor;
import org.dromara.kgf.biz.config.KgfVoiceCloneProperties;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.HashSet;
import java.util.Set;

/** 关闭或未迁移时只返回能力状态，不触碰业务表，避免旧页面因缺表失败。 */
@Component
@RequiredArgsConstructor
public class KgfVoiceProfileAvailability {
    private final KgfVoiceCloneProperties properties;
    private final DataSource dataSource;
    private final VoiceCloneAudioPreparer audio;
    private volatile long checkedAt;
    private volatile boolean schemaReady;

    public boolean hasSchema() {
        long now = System.currentTimeMillis();
        if (now - checkedAt < 5000) return schemaReady;
        synchronized (this) {
            try (Connection connection = dataSource.getConnection();
                 var columns = connection.getMetaData().getColumns(connection.getCatalog(), null, "kgf_voice_profile", null)) {
                Set<String> names = new HashSet<>();
                while (columns.next()) names.add(columns.getString("COLUMN_NAME").toLowerCase(java.util.Locale.ROOT));
                schemaReady = names.containsAll(Set.of("id", "tenant_id", "owner_id", "asset_id", "asset_version",
                    "consent_id", "request_id", "provider_file_id", "provider_voice_id", "clone_submitted",
                    "provider_voice_deleted_at", "provider_file_deleted_at", "consent_evidence_hash", "lease_expires_at", "cleanup_status", "label",
                    "provider", "status", "consent_policy_version", "external_consented_at", "job_id", "error_code",
                    "error_message", "revoked_at", "create_dept", "create_by", "create_time", "update_by", "update_time"));
            } catch (Exception failure) {
                schemaReady = false;
            }
            checkedAt = now;
            return schemaReady;
        }
    }

    public record Capabilities(boolean enabled, boolean available, String reasonCode, String reason,
                               String consentPolicyVersion, String consentStatement, int maxSourceSeconds,
                               int minSourceSeconds, int maxDailyCreations) { }

    public Capabilities capabilities() {
        String code = "ready";
        String reason = "可提交本人声音复刻；云端结果需等待实际任务回执";
        if (!properties.isEnabled()) {
            code = "disabled";
            reason = "个人声音复刻尚未启用";
        } else if (!hasSchema()) {
            code = "migration_required";
            reason = "个人音色数据表尚未迁移或数据库暂不可用，请联系管理员";
        } else if (!audio.available()) {
            code = "decoder_unavailable";
            reason = "服务器 FFmpeg 或 ffprobe 不可用，或解析器正在处理素材，请稍后重试";
        }
        return new Capabilities(properties.isEnabled(), "ready".equals(code), code, reason,
            KgfVoiceProfileService.CONSENT_POLICY_VERSION, KgfVoiceProfileService.CONSENT_STATEMENT,
            300, 10, properties.dailyLimit());
    }
}
