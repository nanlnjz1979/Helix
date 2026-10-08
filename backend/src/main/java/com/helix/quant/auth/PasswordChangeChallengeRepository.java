package com.helix.quant.auth;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * 强制改密挑战的持久化端口（口令过期/首次登录要求改密时签发）。
 * consume 须原子置为已消费，保证同一挑战只能改密一次；revokeAllForUser 用于批量作废旧挑战。
 */
public interface PasswordChangeChallengeRepository {
    /** 为用户创建一个带过期时刻的改密挑战。 */
    PasswordChangeChallengeRecord create(String userId, OffsetDateTime expiresAt);
    /** 按 ID 查询挑战。 */
    Optional<PasswordChangeChallengeRecord> findById(String id);
    /** 原子消费挑战，返回是否消费成功（已消费/不存在返回 false）。 */
    boolean consume(String id);
    /** 作废该用户全部未消费的改密挑战。 */
    void revokeAllForUser(String userId);
}
