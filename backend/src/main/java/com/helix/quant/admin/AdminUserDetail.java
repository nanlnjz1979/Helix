package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

public record AdminUserDetail(
        String id,
        String email,
        String status,
        String role,
        boolean mfaEnabled,
        long activeSessionCount,
        OffsetDateTime createdAt,
        OffsetDateTime lastActiveAt,
        List<AdminUserDeviceSummary> devices,
        List<AdminUserAuditSummary> recentAudits) {

    public AdminUserDetail {
        devices = devices == null ? List.of() : List.copyOf(devices);
        recentAudits = recentAudits == null ? List.of() : List.copyOf(recentAudits);
    }

    public AdminUserSummary summary() {
        return new AdminUserSummary(id, email, status, role, mfaEnabled, activeSessionCount, createdAt, lastActiveAt);
    }
}
