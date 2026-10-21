package com.helix.quant.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.time.Clock;

/**
 * 认证相关 Bean 装配。
 * 注意：访问令牌有效期、签名密钥与 MFA 密钥加密密钥均来自配置；
 * 签名密钥与加密密钥在生产环境必须显式配置，不可依赖代码内置的本地占位默认值。
 */
@Configuration
public class AuthConfiguration {
    // 统一时钟：全部认证时间判定走 UTC，避免宿主机时区差异导致令牌/挑战过期判断不一致。
    @Bean Clock authClock() { return Clock.systemUTC(); }
    /** 登录失败限速；与认证共用同一个 UTC 时钟，便于测试注入固定时间。 */
    @Bean LoginAttemptLimiter loginAttemptLimiter(Clock clock) { return new LoginAttemptLimiter(clock); }
    @Bean TotpProvider totpProvider() { return new LibraryTotpProvider(); }
    // 缺省为空字符串，此时 MfaSecretCipher 构造即失败（fail-fast）：启用 MFA 前必须配置该密钥。
    @Bean MfaSecretCipher mfaSecretCipher(
            @Value("${helix.auth.mfa-encryption-key:}") String encryptionKey) {
        return new MfaSecretCipher(encryptionKey);
    }
    @Bean AuthTokenService authTokenService(
            // 不设默认值：占位串一旦能通过长度校验，漏配环境变量时就会用公开密钥签名。
            @Value("${helix.auth.signing-secret:}") String secret,
            Clock clock,
            // 访问令牌有效期，单位秒，默认 900（15 分钟）。
            @Value("${helix.auth.access-ttl-seconds:900}") long ttl) { return new AuthTokenService(secret, clock, ttl); }
}
