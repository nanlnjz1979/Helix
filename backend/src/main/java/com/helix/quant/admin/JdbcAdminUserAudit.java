package com.helix.quant.admin;

import com.helix.quant.auth.AuthTokenService;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Component;

/** 用户管理审计的 JDBC 实现：写入 {@code audit_logs}（resource_type 固定为 {@code user}）。 */
@Component
public class JdbcAdminUserAudit implements AdminUserAudit {
    private final JdbcOperations jdbc;

    public JdbcAdminUserAudit(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    /** 追加一条用户审计记录；before/after 以 jsonb 落库，id 使用 {@code aud_} 前缀生成。 */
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
