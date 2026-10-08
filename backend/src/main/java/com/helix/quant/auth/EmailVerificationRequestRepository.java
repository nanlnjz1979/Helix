package com.helix.quant.auth;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * 邮箱验证请求的持久化端口。
 * tokenHash 为验证令牌的哈希（不存明文）；sourceHash 为请求来源指纹，用于按来源限流；
 * consume 须原子置为已用，保证同一令牌只能验证一次。
 */
public interface EmailVerificationRequestRepository {
    /** 创建一条验证请求。 */
    EmailVerificationRequestRecord create(EmailVerificationRequestRecord request);
    /** 按令牌哈希查询请求。 */
    Optional<EmailVerificationRequestRecord> findByTokenHash(String tokenHash);
    /** 查询某用户+来源在 [since, now] 内仍有效的最近一条请求，用于限流/复用判定。 */
    Optional<EmailVerificationRequestRecord> findRecentActive(String userId, String sourceHash,
                                                               OffsetDateTime now, OffsetDateTime since);
    /** 原子消费请求，返回是否消费成功。 */
    boolean consume(String id, OffsetDateTime now);
}
