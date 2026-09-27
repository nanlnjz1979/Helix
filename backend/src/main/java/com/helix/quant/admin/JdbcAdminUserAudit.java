package com.helix.quant.admin;

import com.helix.quant.auth.AuthTokenService;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Component;

@Component
public class JdbcAdminUserAudit implements AdminUserAudit {
    private final JdbcOperations jdbc;

    public JdbcAdminUserAudit(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(String actorId, String action, String resourceId, String reason, String outcome,
                       String beforeSummary, String afterSummary) {
        jdbc.update("INSERT INTO audit_logs "
                        + "(id, actor_id, action, resource_type, resource_id, reason, outcome, before_json, after_json) "
                        + "VALUES (?, ?, ?, 'user', ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb))",
                AuthTokenService.newId("aud_"), actorId, action, resourceId, reason, outcome,
                beforeSummary, afterSummary);
    }
}
