package com.helix.quant.backtest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BacktestArtifactControllerTest {
    private MockMvc mockMvc;
    private BacktestRunRepository runs;
    private BacktestArtifactRepository artifacts;
    private ArtifactStoragePort storage;

    @BeforeEach
    void setUp() {
        runs = mock(BacktestRunRepository.class);
        artifacts = mock(BacktestArtifactRepository.class);
        storage = mock(ArtifactStoragePort.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new BacktestArtifactController(runs, artifacts, storage, true))
                .setControllerAdvice(new BacktestExceptionHandler()).build();
    }

    @Test
    void servesAvailableArtifactForOwningUser() throws Exception {
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot("usr_1")));
        BacktestArtifact artifact = artifact(BacktestArtifactStatus.AVAILABLE, null);
        when(artifacts.findByRunAndName("bt_1", "log")).thenReturn(Optional.of(artifact));
        when(storage.read(artifact)).thenReturn(Optional.of(new ArtifactContent("hello".getBytes(), MediaType.TEXT_PLAIN)));

        mockMvc.perform(get("/api/v1/backtests/bt_1/artifacts/log").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
                .andExpect(content().bytes("hello".getBytes()));
    }

    @Test
    void rejectsForeignOwnerBeforeReadingStorage() throws Exception {
        when(runs.findByIdForOwner("bt_1", "usr_2")).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/backtests/bt_1/artifacts/log").header("X-Helix-User-Id", "usr_2"))
                .andExpect(status().isNotFound());

        verifyNoInteractions(storage);
    }

    @Test
    void returnsGoneForExpiredOrRevokedArtifact() throws Exception {
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot("usr_1")));
        when(artifacts.findByRunAndName("bt_1", "log")).thenReturn(Optional.of(artifact(BacktestArtifactStatus.EXPIRED, null)));

        mockMvc.perform(get("/api/v1/backtests/bt_1/artifacts/log").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isGone());

        verifyNoInteractions(storage);
    }

    @Test
    void failsClosedWhenAvailableObjectIsMissing() throws Exception {
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot("usr_1")));
        BacktestArtifact artifact = artifact(BacktestArtifactStatus.AVAILABLE, null);
        when(artifacts.findByRunAndName("bt_1", "log")).thenReturn(Optional.of(artifact));
        when(storage.read(artifact)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/backtests/bt_1/artifacts/log").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsUnsafeArtifactName() throws Exception {
        mockMvc.perform(get("/api/v1/backtests/bt_1/artifacts/%2e%2e%2fsecret")
                        .header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(runs, artifacts, storage);
    }

    private BacktestArtifact artifact(BacktestArtifactStatus status, OffsetDateTime expiresAt) {
        return new BacktestArtifact("art_1", "bt_1", "usr_1", "log", status, "runs/bt_1/log", "txt",
                "text/plain", 5L, "sha256:" + "a".repeat(64),
                OffsetDateTime.of(2026, 8, 15, 10, 0, 0, 0, ZoneOffset.UTC), expiresAt, null);
    }

    private BacktestRunSnapshot snapshot(String ownerId) {
        return new BacktestRunSnapshot("bt_1", ownerId, "sv_1", BacktestRunStatus.SUCCEEDED, 100,
                "result_persisted", "idem", Map.of(),
                OffsetDateTime.of(2026, 8, 15, 9, 0, 0, 0, ZoneOffset.UTC));
    }
}
