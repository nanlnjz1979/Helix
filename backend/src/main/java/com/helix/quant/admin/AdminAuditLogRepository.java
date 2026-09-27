package com.helix.quant.admin;

public interface AdminAuditLogRepository {
    AdminAuditLogPage find(int limit, String action, String resourceType);
}
