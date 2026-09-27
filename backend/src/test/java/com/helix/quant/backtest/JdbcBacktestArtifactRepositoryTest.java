package com.helix.quant.backtest;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class JdbcBacktestArtifactRepositoryTest {
    @Test
    void insertsArtifactWithRunScopedIdempotency() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        BacktestArtifact artifact = new BacktestArtifact("art_1", "bt_1", "usr_1", "log",
                BacktestArtifactStatus.AVAILABLE, "runs/bt_1/log", "json", "application/json", 10L,
                "sha256:" + "b".repeat(64), OffsetDateTime.of(2026, 8, 15, 10, 0, 0, 0, ZoneOffset.UTC), null, null);

        boolean inserted = new JdbcBacktestArtifactRepository(jdbc).saveIfAbsent(artifact);

        assertThat(inserted).isTrue();
        verify(jdbc).update(contains("INSERT INTO backtest_artifacts"), eq(artifact.artifactId()),
                eq(artifact.runId()), eq(artifact.ownerId()), eq(artifact.name()), eq("available"),
                eq(artifact.objectKey()), eq(artifact.format()), eq(artifact.contentType()), eq(artifact.sizeBytes()),
                eq(artifact.sha256()), eq(artifact.createdAt()), eq(artifact.expiresAt()), eq(artifact.revokedAt()));
    }
}
