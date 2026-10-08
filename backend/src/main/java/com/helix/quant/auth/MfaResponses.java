package com.helix.quant.auth;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * MFA 相关响应体集合（仅作序列化载体，无行为）。构造器私有，禁止实例化。
 */
public final class MfaResponses {
    private MfaResponses() {}

    /** 启用流程第一步响应：返回 otpauth URI 供扫码，expiresAt 为该 pending 密钥的失效时刻。 */
    public record MfaSetupResponse(String status, String otpauthUri, OffsetDateTime expiresAt) {}

    /** 启用成功响应：recoveryCodes 为一次性恢复码明文，仅此一次返回，需提示用户妥善保存。 */
    public record MfaEnabledResponse(String status, OffsetDateTime enabledAt,
                                      List<String> recoveryCodes) {}
}
