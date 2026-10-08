package com.helix.quant.auth;

import java.time.OffsetDateTime;

/**
 * MFA 配置记录，每个用户至多一条。
 * status 状态机：pending（已生成密钥、待用户用动态码确认）→ enabled（已生效）；
 * secretCiphertext 为加密后的 TOTP 密钥密文（禁止存明文）；setupExpiresAt 为 pending 态失效时刻。
 */
public record MfaRecord(String userId, String status, String secretCiphertext,
                        OffsetDateTime setupExpiresAt, OffsetDateTime enabledAt,
                        OffsetDateTime createdAt, OffsetDateTime updatedAt) {
    /** 是否处于待确认（未生效）状态。 */
    public boolean isPending() { return "pending".equals(status); }
    /** 是否已生效。 */
    public boolean isEnabled() { return "enabled".equals(status); }
}
