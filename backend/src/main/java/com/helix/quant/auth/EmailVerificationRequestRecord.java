package com.helix.quant.auth;

import java.time.OffsetDateTime;

/**
 * 邮箱验证请求记录。
 * tokenHash 为验证令牌哈希（不存明文）；sourceHash 为请求来源指纹（限流用）；
 * usedAt 非空表示已使用，令牌一次性。
 */
public record EmailVerificationRequestRecord(
        String id,
        String userId,
        String tokenHash,
        OffsetDateTime expiresAt,
        OffsetDateTime usedAt,
        String sourceHash,
        OffsetDateTime createdAt) {
    public boolean isUsable(OffsetDateTime now) {
        return usedAt == null && expiresAt.isAfter(now);
    }
}
