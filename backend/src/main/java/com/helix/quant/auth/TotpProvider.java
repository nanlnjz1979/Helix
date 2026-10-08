package com.helix.quant.auth;

import java.time.Instant;

/**
 * TOTP（基于时间的一次性口令）端口，用于 MFA 动态码的生成与校验。
 * matches 需按时间步长与允许的时钟漂移窗口比对；secret 为共享密钥明文，调用方负责加密存储。
 */
public interface TotpProvider {
    /** 生成一个新的随机 TOTP 共享密钥（Base32）。 */
    String generateSecret();

    /** 构造供验证器 App 扫码的 otpauth:// URI。 */
    String buildUri(String issuer, String account, String secret);

    /** 校验 code 是否与 secret 在当前时刻（含允许漂移）匹配。 */
    boolean matches(String secret, String code, Instant now);
}
