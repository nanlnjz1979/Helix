package com.helix.quant.admin;

/** 用户管理审计写入端口；before/after 为变更前后的状态快照 JSON。 */
public interface AdminUserAudit {
    void record(String actorId, String action, String resourceId, String reason, String outcome,
                String beforeSummary, String afterSummary);
}
