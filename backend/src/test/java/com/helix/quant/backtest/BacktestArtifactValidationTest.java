package com.helix.quant.backtest;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BacktestArtifactValidationTest {
    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 8, 15, 10, 0, 0, 0, ZoneOffset.UTC);

    @Test
    void acceptsAvailableArtifactWithValidatedMetadata() {
        BacktestArtifact artifact = BacktestArtifactValidator.fromPayload(
                "bt_1", "usr_1", "fullResult",
                Map.of("status", "available", "objectKey", "runs/bt_1/full-result.json",
                        "format", "json", "contentType", "application/json", "sizeBytes", 12,
                        "sha256", "sha256:" + "a".repeat(64)), NOW);

        assertThat(artifact.name()).isEqualTo("fullResult");
        assertThat(artifact.ownerId()).isEqualTo("usr_1");
        assertThat(artifact.sizeBytes()).isEqualTo(12L);
        assertThat(artifact.status()).isEqualTo(BacktestArtifactStatus.AVAILABLE);
    }

    @Test
    void rejectsPathTraversalAndPermanentUrl() {
        assertThatThrownBy(() -> BacktestArtifactValidator.fromPayload(
                "bt_1", "usr_1", "../secret",
                Map.of("status", "available", "objectKey", "https://objects.example/secret",
                        "sizeBytes", 1, "sha256", "sha256:" + "a".repeat(64)), NOW))
                .isInstanceOf(BacktestValidationException.class);
    }

    @Test
    void rejectsInvalidChecksumAndNegativeSize() {
        assertThatThrownBy(() -> BacktestArtifactValidator.fromPayload(
                "bt_1", "usr_1", "log",
                Map.of("status", "available", "objectKey", "runs/bt_1/log",
                        "sizeBytes", -1, "sha256", "not-a-checksum"), NOW))
                .isInstanceOf(BacktestValidationException.class);
    }

    @Test
    void rejectsUnknownStatus() {
        assertThatThrownBy(() -> BacktestArtifactValidator.fromPayload(
                "bt_1", "usr_1", "log",
                Map.of("status", "quarantined", "objectKey", "runs/bt_1/log",
                        "sizeBytes", 1, "sha256", "sha256:" + "a".repeat(64)), NOW))
                .isInstanceOf(BacktestValidationException.class);
    }
}
