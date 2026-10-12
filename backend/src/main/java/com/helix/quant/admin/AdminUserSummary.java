package com.helix.quant.admin;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 用户列表项摘要。
 *
 * @param role              取该用户最近一次分配的人员类别 code（可能为 null）
 * @param roleName          同一类别的人类可读名称；前端不再自己维护 code→中文的映射
 * @param mfaEnabled        是否已启用 MFA
 * @param activeSessionCount 未撤销且未过期的会话数
 * @param loginCount        累计登录次数（注册与令牌刷新不计入）
 * @param lastActiveAt      最近一次会话创建时间（无会话时为 null）
 * @param pointsAvailable   可用积分；用户尚未开通积分账户时为 null（区别于「余额为 0」）
 * @param pointsHeld        冻结积分；同上，未开通时为 null
 */
public record AdminUserSummary(
        String id,
        String email,
        String status,
        String role,
        String roleName,
        boolean mfaEnabled,
        long activeSessionCount,
        long loginCount,
        OffsetDateTime createdAt,
        OffsetDateTime lastActiveAt,
        BigDecimal pointsAvailable,
        BigDecimal pointsHeld) {
}
