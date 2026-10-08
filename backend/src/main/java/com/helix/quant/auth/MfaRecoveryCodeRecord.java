package com.helix.quant.auth;

import java.time.OffsetDateTime;

/**
 * MFA 恢复码记录：一次性备用凭据，丢失验证器时用于登录。
 * 只存 codeHash（不存明文）；usedAt 非空表示已消费，恢复码不可重复使用。
 */
public record MfaRecoveryCodeRecord(String id, String userId, String codeHash,
                                    OffsetDateTime usedAt, OffsetDateTime createdAt) {
}
