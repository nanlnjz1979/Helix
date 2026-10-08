package com.helix.quant.auth;

import java.time.OffsetDateTime;

/**
 * 强制改密挑战记录。
 * consumedAt 非空表示已使用（改密成功后置位），保证同一挑战只生效一次；过期后不可再用。
 */
public record PasswordChangeChallengeRecord(String id, String userId,
                                            OffsetDateTime expiresAt,
                                            OffsetDateTime consumedAt,
                                            OffsetDateTime createdAt) {
    /** 挑战当前是否可用：未消费且未过期。 */
    public boolean isUsable(OffsetDateTime now) {
        return consumedAt == null && expiresAt.isAfter(now);
    }
}
