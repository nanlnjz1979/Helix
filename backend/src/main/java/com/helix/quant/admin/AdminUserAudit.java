package com.helix.quant.admin;

public interface AdminUserAudit {
    void record(String actorId, String action, String resourceId, String reason, String outcome,
                String beforeSummary, String afterSummary);
}
