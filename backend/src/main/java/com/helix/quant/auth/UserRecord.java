package com.helix.quant.auth;

import java.time.OffsetDateTime;

/**
 * 用户持久化记录。
 *
 * <p>passwordHash 为单向哈希（禁止明文）；status 为账号状态；mustChangePassword 为 true 时登录后须先改密；
 * emailVerified 为邮箱验证标记。</p>
 *
 * <p>username / fullName / phone 是展示与联系资料，<b>不参与登录与鉴权</b>（登录标识仍是 email），
 * 因此允许为空，仅 username 在非空时要求唯一。</p>
 */
public record UserRecord(String id, String email, String passwordHash, String status,
                         boolean mustChangePassword, boolean emailVerified,
                         OffsetDateTime passwordChangedAt,
                         OffsetDateTime createdAt,
                         String username, String fullName, String phone) {

    /** 便捷构造：显式指定强制改密与邮箱验证标记，资料字段留空。 */
    public UserRecord(String id, String email, String passwordHash, String status,
                      boolean mustChangePassword, boolean emailVerified,
                      OffsetDateTime passwordChangedAt, OffsetDateTime createdAt) {
        this(id, email, passwordHash, status, mustChangePassword, emailVerified, passwordChangedAt,
                createdAt, null, null, null);
    }

    /** 便捷构造：默认视为邮箱已验证、资料字段留空。 */
    public UserRecord(String id, String email, String passwordHash, String status,
                      boolean mustChangePassword, OffsetDateTime passwordChangedAt,
                      OffsetDateTime createdAt) {
        this(id, email, passwordHash, status, mustChangePassword, true, passwordChangedAt, createdAt);
    }

    /** 便捷构造：默认不强制改密、邮箱视为已验证、无改密时刻与资料字段。 */
    public UserRecord(String id, String email, String passwordHash, String status,
                      OffsetDateTime createdAt) {
        this(id, email, passwordHash, status, false, true, null, createdAt);
    }

    /** 换掉邮箱与口令相关凭据、保留资料字段（改密/改邮箱时使用）。 */
    public UserRecord withCredentials(String email, String passwordHash, boolean mustChangePassword,
                                      OffsetDateTime passwordChangedAt) {
        return new UserRecord(id, email, passwordHash, status, mustChangePassword, emailVerified,
                passwordChangedAt, createdAt, username, fullName, phone);
    }
}
