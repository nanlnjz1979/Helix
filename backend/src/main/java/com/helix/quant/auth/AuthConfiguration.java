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
    @Bean TotpProvider totpProvider() { return new LibraryTotpProvider(); }
    // 缺省为空字符串，此时 MfaSecretCipher 构造即失败（fail-fast）：启用 MFA 前必须配置该密钥。
    @Bean MfaSecretCipher mfaSecretCipher(
            @Value("${helix.auth.mfa-encryption-key:}") String encryptionKey) {
        return new MfaSecretCipher(encryptionKey);
    }
    @Bean AuthTokenService authTokenService(
            // 默认值为仅供本地开发的占位密钥，生产环境必须通过配置覆盖。
            @Value("${helix.auth.signing-secret:change-me-in-local-only-01234567890123456789}") String secret,
            Clock clock,
            // 访问令牌有效期，单位秒，默认 900（15 分钟）。
            @Value("${helix.auth.access-ttl-seconds:900}") long ttl) { return new AuthTokenService(secret, clock, ttl); }
}
