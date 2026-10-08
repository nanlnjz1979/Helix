package com.helix.quant.auth;

import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.time.OffsetDateTime;

/**
 * 邮件投递的「未启用」降级实现：当 helix.auth.mail.enabled 未开启（含缺省）时装配。
 * 所有投递方法直接抛异常，使重置/验证请求快速失败而非静默丢失，避免用户误以为邮件已发出。
 */
@Component
@ConditionalOnProperty(name = "helix.auth.mail.enabled", havingValue = "false", matchIfMissing = true)
public class UnavailablePasswordResetDelivery implements PasswordResetDelivery, EmailVerificationDelivery {
    @Override
    public void deliver(String email, String token, OffsetDateTime expiresAt) {
        throw new PasswordResetDeliveryUnavailableException();
    }

    @Override
    public void deliverVerification(String email, String token, OffsetDateTime expiresAt) {
        throw new PasswordResetDeliveryUnavailableException();
    }
}
