package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

/** 用户详情：摘要字段 + 设备列表与最近审计；两个列表 null 归一化为空、均为不可变副本。 */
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

    /** 投影出摘要视图（去掉设备与审计明细）。 */
    public AdminUserSummary summary() {
        return new AdminUserSummary(id, email, status, role, mfaEnabled, activeSessionCount, createdAt, lastActiveAt);
    }
}
