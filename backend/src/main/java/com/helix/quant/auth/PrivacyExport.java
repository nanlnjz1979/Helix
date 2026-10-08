package com.helix.quant.auth;

import java.time.OffsetDateTime;

/**
 * 隐私导出持久化记录。
 * payloadJson 为生成时的用户数据快照；downloadedAt 非空表示已下载过；
 * expiresAt 之后该导出不可再下载（快照可能被清理）。
 */
public record PrivacyExport(String id, String userId, String scope, String payloadJson,
                            OffsetDateTime expiresAt, OffsetDateTime downloadedAt,
                            OffsetDateTime createdAt) {
}
