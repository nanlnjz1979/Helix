package com.helix.quant.auth;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Component;

@Component
public class JdbcPrivacyExportAudit implements PrivacyExportAudit {
    private final JdbcOperations jdbc;

    public JdbcPrivacyExportAudit(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void requested(String userId, String exportId, String scope) {
        jdbc.update("INSERT INTO audit_logs "
                        + "(id, actor_id, action, resource_type, resource_id, reason, outcome, "
                        + "before_json, after_json, occurred_at, created_at) "
                        + "VALUES (?, ?, 'PRIVACY_EXPORT_REQUESTED', 'privacy_export', ?, ?, 'SUCCESS', "
                        + "'{}'::jsonb, jsonb_build_object('scope', ?), CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                AuthTokenService.newId("aud_"), userId, exportId, "identity privacy export", scope);
    }
}
