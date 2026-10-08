package com.helix.quant.auth;

import java.time.OffsetDateTime;

/**
 * 会话持久化记录。
 * 只存 refreshTokenHash（不存刷新令牌原文）；revokedAt 非空表示已撤销，
 * 过期（expiresAt 已过）或已撤销的会话均不得再换取新令牌。
 */
public record SessionRecord(String id, String userId, String refreshTokenHash,
                            OffsetDateTime expiresAt, OffsetDateTime revokedAt, OffsetDateTime createdAt) {
}
