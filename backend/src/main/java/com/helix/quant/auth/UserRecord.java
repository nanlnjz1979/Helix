package com.helix.quant.auth;

import java.time.OffsetDateTime;

/**
 * 用户持久化记录。
 * passwordHash 为单向哈希（禁止明文）；status 为账号状态；mustChangePassword 为 true 时登录后须先改密；
 * emailVerified 为邮箱验证标记。
 */
public record UserRecord(String id, String email, String passwordHash, String status,
                         boolean mustChangePassword, boolean emailVerified,
                         OffsetDateTime passwordChangedAt,
                         OffsetDateTime createdAt) {
    /** 便捷构造：默认视为邮箱已验证。 */
    public UserRecord(String id, String email, String passwordHash, String status,
                      boolean mustChangePassword, OffsetDateTime passwordChangedAt,
                      OffsetDateTime createdAt) {
        this(id, email, passwordHash, status, mustChangePassword, true, passwordChangedAt, createdAt);
    }

    /** 便捷构造：默认不强制改密、邮箱视为已验证、无改密时刻。 */
    public UserRecord(String id, String email, String passwordHash, String status,
                      OffsetDateTime createdAt) {
        this(id, email, passwordHash, status, false, true, null, createdAt);
    }
}
