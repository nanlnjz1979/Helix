package com.helix.quant.auth;

import java.util.Optional;

/**
 * 用户持久化端口。
 * email 唯一且按大小写不敏感比较；passwordHash 为单向哈希；status 为账号状态（如启用/停用）；
 * mustChangePassword 为 true 时登录后须先完成改密。
 */
public interface UserRepository {
    /** 按邮箱查询（大小写不敏感）。 */
    Optional<UserRecord> findByEmail(String email);
    /** 按用户 ID 查询。 */
    Optional<UserRecord> findById(String id);
    /** 插入新用户并返回落库后的记录。 */
    UserRecord insert(UserRecord user);
    /** 标记邮箱已验证并记录验证时刻。 */
    void markEmailVerified(String userId, java.time.OffsetDateTime verifiedAt);
    /** 更新邮箱与口令相关凭据（改密/改邮箱时使用）。 */
    void updateCredentials(String userId, String email, String passwordHash,
                           boolean mustChangePassword, java.time.OffsetDateTime passwordChangedAt);
}
