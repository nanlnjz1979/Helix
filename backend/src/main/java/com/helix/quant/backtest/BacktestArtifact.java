package com.helix.quant.backtest;

import java.time.OffsetDateTime;

public record BacktestArtifact(String artifactId, String runId, String ownerId, String name,
                               BacktestArtifactStatus status, String objectKey, String format,
                               String contentType, Long sizeBytes, String sha256,
                               OffsetDateTime createdAt, OffsetDateTime expiresAt,
                               OffsetDateTime revokedAt) {
}
