package com.helix.quant.backtest;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

final class BacktestArtifactValidator {
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");
    private static final Pattern SHA256 = Pattern.compile("sha256:[0-9a-f]{64}");

    private BacktestArtifactValidator() { }

    static void requireSafeName(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new BacktestValidationException("artifact 名称不合法");
        }
    }

    static BacktestArtifact fromPayload(String runId, String ownerId, String name,
                                        Map<String, Object> payload, OffsetDateTime now) {
        if (runId == null || runId.isBlank() || ownerId == null || ownerId.isBlank()
                || payload == null) {
            throw new BacktestValidationException("artifact 元数据不合法");
        }
        requireSafeName(name);
        BacktestArtifactStatus status = BacktestArtifactStatus.fromWireValue(payload.get("status"));
        String objectKey = text(payload.get("objectKey"));
        String format = text(payload.get("format"));
        String contentType = text(payload.get("contentType"));
        String sha256 = text(payload.get("sha256"));
        Long sizeBytes = longValue(payload.get("sizeBytes"));
        if (objectKey != null && (objectKey.startsWith("/") || objectKey.contains("..")
                || objectKey.contains("://") || objectKey.contains("\\"))) {
            throw new BacktestValidationException("artifact object key 不合法");
        }
        if (status == BacktestArtifactStatus.AVAILABLE && (objectKey == null || sha256 == null || sizeBytes == null)) {
            throw new BacktestValidationException("可用 artifact 缺少对象元数据");
        }
        if (sizeBytes != null && sizeBytes < 0) throw new BacktestValidationException("artifact 大小不合法");
        if (sha256 != null && !SHA256.matcher(sha256).matches()) {
            throw new BacktestValidationException("artifact checksum 不合法");
        }
        OffsetDateTime expiresAt = date(payload.get("expiresAt"));
        OffsetDateTime revokedAt = date(payload.get("revokedAt"));
        return new BacktestArtifact(
                text(payload.get("artifactId")) == null ? "art_" + UUID.randomUUID() : text(payload.get("artifactId")),
                runId, ownerId, name, status, objectKey, format, contentType, sizeBytes, sha256,
                now, expiresAt, revokedAt);
    }

    private static String text(Object value) {
        return value == null || value.toString().isBlank() ? null : value.toString();
    }

    private static Long longValue(Object value) {
        if (value == null) return null;
        try { return new java.math.BigDecimal(value.toString()).longValueExact(); }
        catch (RuntimeException exception) { throw new BacktestValidationException("artifact 大小不合法"); }
    }

    private static OffsetDateTime date(Object value) {
        String text = text(value);
        if (text == null) return null;
        try { return OffsetDateTime.parse(text); }
        catch (RuntimeException exception) { throw new BacktestValidationException("artifact 时间不合法"); }
    }
}
