package com.helix.quant.auth;

import java.time.OffsetDateTime;

/**
 * MFA 二次验证挑战记录（登录时先校验口令、再校验动态码的中间态）。
 * attemptCount 为已尝试次数，达到上限（5）后挑战作废以防暴力枚举；consumedAt 非空表示已成功消费。
 */
public record MfaChallengeRecord(String id, String userId, OffsetDateTime expiresAt,
                                 int attemptCount, OffsetDateTime consumedAt,
                                 OffsetDateTime createdAt) {
    /** 挑战当前是否仍可用于校验：未消费、未超次数、未过期。 */
    public boolean isUsable(OffsetDateTime now) {
        return consumedAt == null && attemptCount < 5 && expiresAt.isAfter(now);
    }
}
