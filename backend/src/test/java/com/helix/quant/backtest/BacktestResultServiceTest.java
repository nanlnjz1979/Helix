package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.List;
import java.math.BigDecimal;
import java.math.BigDecimal;
import com.helix.quant.entitlement.PointsLedgerRepository;
import com.helix.quant.entitlement.BacktestQuotaService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BacktestResultServiceTest {
    private BacktestResultRepository results;
    private BacktestRunRepository runs;
    private ObjectMapper mapper;
    private PointsLedgerRepository points;
    private BacktestTradeRepository trades;
    private BacktestPositionRepository positions;
    private BacktestArtifactRepository artifactRepository;
    private BacktestResultService service;

    @BeforeEach
    void setUp() {
        results = mock(BacktestResultRepository.class);
        runs = mock(BacktestRunRepository.class);
        mapper = new ObjectMapper().findAndRegisterModules();
        points = mock(PointsLedgerRepository.class);
        trades = mock(BacktestTradeRepository.class);
        positions = mock(BacktestPositionRepository.class);
        artifactRepository = mock(BacktestArtifactRepository.class);
        when(runs.updateStatus(anyString(), any(), any(), anyInt(), anyString())).thenReturn(true);
        service = new BacktestResultService(results, runs, mapper, points, null, null, null, null, artifactRepository);
    }

    @Test
    void queuedRunBecomesSucceededWhenResultArrives() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.QUEUED)));
        when(results.insertIfAbsent(any(BacktestResult.class))).thenReturn(true);

        service.accept("bt_1", result(Map.of(
                "startValue", 100000, "endValue", 101000, "totalReturn", 0.01,
                "maxDrawdown", 0.02, "tradeCount", 1)));

        verify(runs).updateStatus("bt_1", BacktestRunStatus.QUEUED, BacktestRunStatus.SUCCEEDED,
                100, "result_persisted");
    }

    @Test
    void storesValidResultAndCompletesPersistingRun() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.PERSISTING)));
        when(results.insertIfAbsent(any(BacktestResult.class))).thenReturn(true);
        BacktestResult result = result(Map.of("totalReturn", 0.12));

        BacktestResultAcceptance accepted = service.accept("bt_1", result);

        assertThat(accepted.duplicate()).isFalse();
        verify(results).insertIfAbsent(result);
        verify(runs).updateStatus("bt_1", BacktestRunStatus.PERSISTING, BacktestRunStatus.SUCCEEDED,
                100, "result_persisted");
        verify(points).settle("usr_1", "bt_1", new BigDecimal("7"), "backtest_succeeded");
    }

    @Test
    void persistsOptionalTradeAndPositionDetailsWithoutChangingCoreResultContract() {
        service = new BacktestResultService(results, runs, mapper, points, null, null, trades, positions);
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.PERSISTING)));
        when(results.insertIfAbsent(any(BacktestResult.class))).thenReturn(true);
        BacktestResult result = resultWithDetails();

        service.accept("bt_1", result);

        verify(trades).replaceForRun(eq("bt_1"), eq("usr_1"), argThat(items ->
                items.size() == 1 && "tr_1".equals(items.get(0).tradeId())));
        verify(positions).replaceForRun(eq("bt_1"), eq("usr_1"), argThat(items ->
                items.size() == 1 && "000001.SZ".equals(items.get(0).symbol())));
    }

    @Test
    void persistsDailyTradeDetailsWhenWorkerReturnsTradeDateWithoutTime() {
        service = new BacktestResultService(results, runs, mapper, points, null, null, trades, positions);
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.PERSISTING)));
        when(results.insertIfAbsent(any(BacktestResult.class))).thenReturn(true);
        BacktestResult result = resultWithDailyTradeDate();

        service.accept("bt_1", result);

        verify(trades).replaceForRun(eq("bt_1"), eq("usr_1"), argThat(items ->
                items.size() == 1
                        && "tr_daily".equals(items.get(0).tradeId())
                        && OffsetDateTime.of(2026, 8, 13, 0, 0, 0, 0, ZoneOffset.UTC)
                        .equals(items.get(0).executedAt())));
    }

    @Test
    void storesFailedResultAndMarksRunFailed() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.RUNNING)));
        when(results.insertIfAbsent(any(BacktestResult.class))).thenReturn(true);
        BacktestResult failed = result(Map.of("errorCode", "CHILD_PROCESS_FAILED")).withStatus("failed");
        BacktestResult result = failed.withChecksum(BacktestResultChecksum.sha256(mapper, failed));

        service.accept("bt_1", result);

        verify(runs).updateStatus("bt_1", BacktestRunStatus.RUNNING, BacktestRunStatus.FAILED,
                100, "result_failed");
        verify(points).refund("usr_1", "bt_1", "execution_failed");
    }

    @Test
    void duplicateResultIsAcknowledgedWithoutRepeatingTransition() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.SUCCEEDED)));
        when(results.insertIfAbsent(any(BacktestResult.class))).thenReturn(false);

        BacktestResultAcceptance accepted = service.accept("bt_1", result(Map.of("totalReturn", 0.12)));

        assertThat(accepted.duplicate()).isTrue();
        verify(runs, never()).updateStatus(anyString(), any(), any(), anyInt(), anyString());
        verifyNoInteractions(points);
    }

    @Test
    void ignoresLateResultAfterWatchdogTimedOutTheRun() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.TIMED_OUT)));

        BacktestResultAcceptance accepted = service.accept("bt_1", result(Map.of(
                "startValue", 100000, "endValue", 101000, "totalReturn", 0.01,
                "maxDrawdown", 0.02, "tradeCount", 1)));

        assertThat(accepted.duplicate()).isFalse();
        assertThat(accepted.ignored()).isTrue();
        verify(results, never()).insertIfAbsent(any());
        verify(runs, never()).updateStatus(anyString(), any(), any(), anyInt(), anyString());
        verifyNoInteractions(points);
    }

    @Test
    void settlesWhenSucceededEventAlreadyMovedRunToTerminalState() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.SUCCEEDED)));
        when(results.insertIfAbsent(any(BacktestResult.class))).thenReturn(true);

        service.accept("bt_1", result(Map.of("totalReturn", 0.12)));

        verify(points).settle("usr_1", "bt_1", new BigDecimal("7"), "backtest_succeeded");
        verify(runs, never()).updateStatus(anyString(), any(), any(), anyInt(), anyString());
    }

    @Test
    void releasesQuotaAndPersistsRuntimeUsageWhenResultArrivesAfterTerminalEvent() {
        BacktestQuotaService quota = mock(BacktestQuotaService.class);
        BacktestResourceUsageRepository usage = mock(BacktestResourceUsageRepository.class);
        service = new BacktestResultService(results, runs, mapper, points, quota, usage);
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.SUCCEEDED)));
        when(results.insertIfAbsent(any(BacktestResult.class))).thenReturn(true);

        service.accept("bt_1", result(Map.of("totalReturn", 0.12)));

        verify(quota).release("usr_1", "bt_1");
        verify(usage).upsert(argThat(value -> "1.0.0".equals(value.sdkVersion())));
    }

    @Test
    void rejectsChecksumMismatch() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.PERSISTING)));
        BacktestResult invalid = new BacktestResult("res_1", "bt_1", "1.0", "succeeded",
                OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC),
                Map.of("totalReturn", 0.12), Map.of(), Map.of(), Map.of(), "sha256:bad");

        assertThatThrownBy(() -> service.accept("bt_1", invalid))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("checksum");
        verifyNoInteractions(results);
    }

    @Test
    void checksumIsStableWhenNestedObjectFieldOrderDiffers() {
        BacktestResult first = result(Map.of("z", Map.of("b", 2, "a", 1), "totalReturn", 0.12));
        BacktestResult second = result(Map.of("totalReturn", 0.12, "z", Map.of("a", 1, "b", 2)));

        assertThat(BacktestResultChecksum.sha256(mapper, first))
                .isEqualTo(BacktestResultChecksum.sha256(mapper, second));
    }

    @Test
    void checksumUsesIsoStringForGeneratedAtAcrossServices() {
        BacktestResult value = result(Map.of("totalReturn", 0.12));

        assertThat(BacktestResultChecksum.sha256(mapper, value))
                .isEqualTo("sha256:dca0e2d09038d98e66ceab0346fdc3dee05027b2e9596d3eb63d5807f91fc0c4");
    }

    @Test
    void checksumUsesDecimalNumberTextAcrossServices() {
        BacktestResult value = new BacktestResult("res_1", "bt_1", "1.0", "succeeded",
                OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC),
                Map.of("totalReturn", -0.19607495500000005),
                Map.of("equityCurve", List.of(Map.of(
                        "dailyReturn", -6.021447555992765e-05,
                        "normalizedValue", 0.9996993999999999))),
                Map.of(), Map.of("actualPoints", 7), "");

        assertThat(BacktestResultChecksum.sha256(mapper, value))
                .isEqualTo("sha256:2c3f96d6c08c37dc10406b3efcda121a350641a5c36eaa19020d29e527e44c36");
    }

    @Test
    void checksumCollapsesSignedZeroAcrossServices() {
        BacktestResult negativeZero = result(Map.of("downCapture", -0.0));
        BacktestResult positiveZero = result(Map.of("downCapture", 0.0));

        assertThat(BacktestResultChecksum.sha256(mapper, negativeZero))
                .isEqualTo(BacktestResultChecksum.sha256(mapper, positiveZero));
    }

    @Test
    void returnsResultOnlyForOwningRun() {
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.SUCCEEDED)));
        BacktestResult stored = result(Map.of("totalReturn", 0.12));
        when(results.findByRunId("bt_1")).thenReturn(Optional.of(stored));

        assertThat(service.getForOwner("bt_1", "usr_1")).contains(stored);
        verify(results).findByRunId("bt_1");
    }

    @Test
    void reportsResultNotReadyWhenRunHasNoStoredResult() {
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.RUNNING)));
        when(results.findByRunId("bt_1")).thenReturn(Optional.empty());

        assertThat(service.getForOwner("bt_1", "usr_1")).isEmpty();
    }

    @Test
    void validatesAndStoresResultArtifactBeforeCompletingRun() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.PERSISTING)));
        when(results.insertIfAbsent(any(BacktestResult.class))).thenReturn(true);
        when(artifactRepository.saveIfAbsent(any(BacktestArtifact.class))).thenReturn(true);
        BacktestResult draft = resultWithArtifact();

        service.accept("bt_1", draft);

        verify(artifactRepository).saveIfAbsent(argThat(artifact ->
                "fullResult".equals(artifact.name()) && "usr_1".equals(artifact.ownerId())
                        && artifact.sizeBytes() == 12L));
    }

    @Test
    void rejectsInvalidResultArtifactBeforeInsertingResult() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.PERSISTING)));
        BacktestResult invalidDraft = resultWithArtifact(Map.of("status", "available", "objectKey", "../secret",
                "sizeBytes", 12, "sha256", "sha256:" + "a".repeat(64)));
        BacktestResult invalid = invalidDraft.withChecksum(BacktestResultChecksum.sha256(mapper, invalidDraft));

        assertThatThrownBy(() -> service.accept("bt_1", invalid))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("artifact");
        verifyNoInteractions(results);
    }

    @Test
    void failedResultRecordsStableErrorCodeAndKeepsChecksumFields() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.RUNNING)));
        when(results.insertIfAbsent(any(BacktestResult.class))).thenReturn(true);
        BacktestResult result = failedResult("STRATEGY_EXECUTION_FAILED");

        service.accept("bt_1", result);

        verify(runs).recordErrorCode("bt_1", "STRATEGY_EXECUTION_FAILED");
        assertThat(BacktestResultChecksum.sha256(mapper, result)).isEqualTo(result.payloadSha256());
    }

    @Test
    void timedOutResultKeepsTimeoutStateAndWorkerErrorCode() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.RUNNING)));
        when(results.insertIfAbsent(any(BacktestResult.class))).thenReturn(true);
        BacktestResult draft = failedResult("WALL_TIME_LIMIT_EXCEEDED").withStatus("timed_out");
        BacktestResult timedOut = draft.withChecksum(BacktestResultChecksum.sha256(mapper, draft));

        service.accept("bt_1", timedOut);

        verify(runs).updateStatus("bt_1", BacktestRunStatus.RUNNING, BacktestRunStatus.TIMED_OUT,
                100, "result_timed_out");
        verify(runs).recordErrorCode("bt_1", "WALL_TIME_LIMIT_EXCEEDED");
        verify(points).refund("usr_1", "bt_1", "execution_timeout");
    }

    @Test
    void failedResultWithoutErrorCodeRecordsResultFailed() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.RUNNING)));
        when(results.insertIfAbsent(any(BacktestResult.class))).thenReturn(true);

        service.accept("bt_1", failedResult(null));

        verify(runs).recordErrorCode("bt_1", "RESULT_FAILED");
    }

    @Test
    void returnsSanitizedArtifactMetadataWithControlledDownloadPath() {
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.SUCCEEDED)));
        BacktestResult stored = result(Map.of("totalReturn", 0.12));
        when(results.findByRunId("bt_1")).thenReturn(Optional.of(stored));
        when(artifactRepository.findByRun("bt_1")).thenReturn(List.of(new BacktestArtifact("art_1", "bt_1", "usr_1",
                "fullResult", BacktestArtifactStatus.AVAILABLE, "runs/bt_1/full-result.json", "json",
                "application/json", 12L, "sha256:" + "a".repeat(64), stored.generatedAt(), null, null)));

        BacktestResult result = service.getForOwner("bt_1", "usr_1").orElseThrow();

        assertThat(result.artifacts()).containsKey("fullResult");
        @SuppressWarnings("unchecked") Map<String, Object> view = (Map<String, Object>) result.artifacts().get("fullResult");
        assertThat(view).containsEntry("downloadUrl", "/api/v1/backtests/bt_1/artifacts/fullResult");
        assertThat(view).doesNotContainKey("objectKey");
    }

    private BacktestResult failedResult(String errorCode) {
        BacktestResult draft = new BacktestResult("res_1", "bt_1", "1.0", "failed",
                OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC), Map.of(),
                Map.of(), Map.of(), Map.of(), "").withErrorCode(errorCode);
        return draft.withChecksum(BacktestResultChecksum.sha256(mapper, draft));
    }

    private BacktestResult result(Map<String, Object> summary) {
        BacktestResult draft = new BacktestResult("res_1", "bt_1", "1.0", "succeeded",
                OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC), summary,
                Map.of("equity", java.util.List.of(Map.of("date", "2026-08-13", "value", 1.12))),
                Map.of(), Map.of("sdkVersion", "1.0.0", "actualPoints", 7), "");
        return draft.withChecksum(BacktestResultChecksum.sha256(mapper, draft));
    }

    private BacktestResult resultWithArtifact() {
        return resultWithArtifact(Map.of("status", "available", "objectKey", "runs/bt_1/full-result.json",
                "format", "json", "contentType", "application/json", "sizeBytes", 12,
                "sha256", "sha256:" + "a".repeat(64)));
    }

    private BacktestResult resultWithArtifact(Map<String, Object> artifact) {
        BacktestResult draft = new BacktestResult("res_1", "bt_1", "1.0", "succeeded",
                OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC), Map.of(), Map.of(), Map.of(),
                Map.of("fullResult", artifact), Map.of("actualPoints", 7), "");
        return draft.withChecksum(BacktestResultChecksum.sha256(mapper, draft));
    }

    private BacktestResult resultWithDetails() {
        BacktestResult draft = new BacktestResult("res_1", "bt_1", "1.0", "succeeded",
                OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC), Map.of(),
                Map.of(
                        "trades", List.of(Map.ofEntries(
                                Map.entry("tradeId", "tr_1"),
                                Map.entry("orderId", "ord_1"),
                                Map.entry("executedAt", "2026-08-13T09:30:00+08:00"),
                                Map.entry("symbol", "000001.SZ"),
                                Map.entry("name", "平安银行"),
                                Map.entry("side", "buy"),
                                Map.entry("positionEffect", "open"),
                                Map.entry("quantity", 100),
                                Map.entry("price", 10.25),
                                Map.entry("grossAmount", 1025),
                                Map.entry("commission", 1),
                                Map.entry("tax", 0),
                                Map.entry("slippage", 0),
                                Map.entry("netCashFlow", -1026),
                                Map.entry("realizedPnl", 0))),
                        "positions", List.of(Map.of(
                                "date", "2026-08-13",
                                "symbol", "000001.SZ",
                                "name", "平安银行",
                                "quantity", 100,
                                "marketValue", 1050,
                                "costBasis", 1000,
                                "unrealizedPnl", 50,
                                "weight", 1))),
                Map.of(), Map.of(), "");
        return draft.withChecksum(BacktestResultChecksum.sha256(mapper, draft));
    }

    private BacktestResult resultWithDailyTradeDate() {
        BacktestResult draft = new BacktestResult("res_1", "bt_1", "1.0", "succeeded",
                OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC), Map.of(),
                Map.of("trades", List.of(Map.of(
                        "tradeId", "tr_daily",
                        "executedAt", "2026-08-13",
                        "symbol", "000001.SZ",
                        "side", "buy",
                        "quantity", 100,
                        "price", 10.25))),
                Map.of(), Map.of(), "");
        return draft.withChecksum(BacktestResultChecksum.sha256(mapper, draft));
    }

    private static BacktestRunSnapshot snapshot(BacktestRunStatus status) {
        return new BacktestRunSnapshot("bt_1", "usr_1", "sv_1", status, 80,
                status.name().toLowerCase(), "idem-123", Map.of(),
                OffsetDateTime.of(2026, 8, 13, 9, 0, 0, 0, ZoneOffset.UTC),
                new BigDecimal("10"), new BigDecimal("10"), 1,
                OffsetDateTime.of(2026, 8, 13, 9, 5, 0, 0, ZoneOffset.UTC));
    }
}
