package com.helix.quant.auth;

import java.time.OffsetDateTime;

/**
 * 邮箱验证投递端口：把验证令牌送达用户邮箱，隔离具体邮件通道。
 * token 为一次性验证凭据，实现方不得记录明文；expiresAt 为令牌失效时刻。
 */
public interface EmailVerificationDelivery {
    /** 向 email 投递验证令牌；expiresAt 用于在邮件正文中告知有效期。 */
    void deliverVerification(String email, String token, OffsetDateTime expiresAt);
}
