package com.helix.quant.admin;

import java.time.OffsetDateTime;

/**
 * 用户列表项摘要。
 *
 * @param role              取该用户最近一次分配的人员类别 code（可能为 null）
 * @param mfaEnabled        是否已启用 MFA
 * @param activeSessionCount 未撤销且未过期的会话数
 * @param lastActiveAt      最近一次会话创建时间（无会话时为 null）
 */
public record AdminUserSummary(
        String id,
        String email,
        String status,
        String role,
        boolean mfaEnabled,
        long activeSessionCount,
        OffsetDateTime createdAt,
        OffsetDateTime lastActiveAt) {
}
