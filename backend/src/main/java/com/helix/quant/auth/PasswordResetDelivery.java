package com.helix.quant.auth;

import java.time.OffsetDateTime;

/**
 * 密码重置投递端口：把重置令牌送达用户邮箱。
 * token 为一次性重置凭据，实现方不得记录明文；expiresAt 为令牌失效时刻。
 */
public interface PasswordResetDelivery {
    /** 向 email 投递重置令牌；expiresAt 用于在邮件正文中告知有效期。 */
    void deliver(String email, String token, OffsetDateTime expiresAt);
}
