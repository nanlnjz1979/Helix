package com.helix.quant.backtest;

import java.time.OffsetDateTime;

/**
 * 回测产物元数据（对象存储中的一份可下载文件）。
 *
 * <p>归属由 {@code ownerId} 决定，越权访问在查询层按 owner 过滤。{@code status} 为生命周期
 * 状态（见 {@link BacktestArtifactStatus}）；{@code objectKey} 为对象存储键；{@code sha256}
 * 为内容校验和（{@code sha256:} 前缀）。{@code expiresAt}/{@code revokedAt} 到期或撤销后
 * 不再可下载。时间为 UTC 偏移时间。</p>
 */
public record BacktestArtifact(String artifactId, String runId, String ownerId, String name,
                               BacktestArtifactStatus status, String objectKey, String format,
                               String contentType, Long sizeBytes, String sha256,
                               OffsetDateTime createdAt, OffsetDateTime expiresAt,
                               OffsetDateTime revokedAt) {
}
