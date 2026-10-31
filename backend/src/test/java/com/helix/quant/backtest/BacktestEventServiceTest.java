package com.helix.quant.backtest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.entitlement.PointsLedgerRepository;
import com.helix.quant.entitlement.BacktestQuotaService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BacktestEventServiceTest {
    private BacktestEventRepository events;
    private BacktestRunRepository runs;
    private BacktestEventService service;

    @BeforeEach
    void setUp() {
        events = mock(BacktestEventRepository.class);
        runs = mock(BacktestRunRepository.class);
        service = new BacktestEventService(events, runs, new ObjectMapper());
    }

    @Test
    void acceptsNewRunningEventAndMovesRunForward() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.QUEUED, 20)));
        when(events.insertIfAbsent(any(BacktestEvent.class))).thenReturn(true);

        BacktestEventAcceptance result = service.accept("bt_1", event(3, "running", Map.of("progress", 35)));

        assertThat(result.duplicate()).isFalse();
        verify(runs).updateStatus("bt_1", BacktestRunStatus.QUEUED, BacktestRunStatus.RUNNING, 35, "running");
    }

    @Test
    void progressEventUpdatesStageWithoutChangingStatus() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.RUNNING, 10)));
        when(events.insertIfAbsent(any(BacktestEvent.class))).thenReturn(true);

        service.accept("bt_1", event(6, "progress", Map.of(
                "progress", 40, "stage", "running", "completedDates", 12, "totalDates", 240)));

        verify(runs).updateStatus("bt_1", BacktestRunStatus.RUNNING, BacktestRunStatus.RUNNING, 40, "running");
    }

    @Test
    void runningEventStoresPayloadStage() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.QUEUED, 0)));
        when(events.insertIfAbsent(any(BacktestEvent.class))).thenReturn(true);

        service.accept("bt_1", event(3, "running", Map.of("progress", 5, "stage", "loading_data")));

        verify(runs).updateStatus("bt_1", BacktestRunStatus.QUEUED, BacktestRunStatus.RUNNING, 5, "loading_data");
    }

    @Test
    void duplicateSequenceIsAcknowledgedWithoutRepeatingTransition() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.RUNNING, 35)));
        when(events.insertIfAbsent(any(BacktestEvent.class))).thenReturn(false);

        BacktestEventAcceptance result = service.accept("bt_1", event(3, "running", Map.of("progress", 35)));

        assertThat(result.duplicate()).isTrue();
        verify(runs, never()).updateStatus(anyString(), any(), any(), anyInt(), anyString());
    }

    @Test
    void staleEventIsRecordedButCannotRegressRunStatus() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.SUCCEEDED, 100)));
        when(events.insertIfAbsent(any(BacktestEvent.class))).thenReturn(true);

        service.accept("bt_1", event(2, "running", Map.of("progress", 40)));

        verify(runs, never()).updateStatus(anyString(), any(), any(), anyInt(), anyString());
    }

    @Test
    void successEventWaitsForPersistedResultBeforeTerminalState() {
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.PERSISTING, 95)));
        when(events.insertIfAbsent(any(BacktestEvent.class))).thenReturn(true);
        when(runs.updateStatus(anyString(), any(), any(), anyInt(), anyString())).thenReturn(true);

        service.accept("bt_1", event(6, "succeeded", Map.of("progress", 100, "stage", "completed")));

        verify(runs).updateStatus("bt_1", BacktestRunStatus.PERSISTING, BacktestRunStatus.PERSISTING,
                100, "completed");
    }

    @Test
    void terminalFailureEventRefundsHeldPointsExactlyOnce() {
        PointsLedgerRepository points = mock(PointsLedgerRepository.class);
        service = new BacktestEventService(events, runs, new ObjectMapper(), points);
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.RUNNING, 35)));
        when(events.insertIfAbsent(any(BacktestEvent.class))).thenReturn(true);
        when(runs.updateStatus(anyString(), any(), any(), anyInt(), anyString())).thenReturn(true);

        service.accept("bt_1", event(4, "failed", Map.of(
                "progress", 100, "errorCode", "CLICKHOUSE_DATA_INVALID")));

        verify(runs).updateStatus("bt_1", BacktestRunStatus.RUNNING, BacktestRunStatus.FAILED, 100, "failed");
        verify(runs).recordErrorCode("bt_1", "CLICKHOUSE_DATA_INVALID");
        verify(points).refund("usr_1", "bt_1", "failed");
    }

    @Test
    void terminalCancellationReleasesQuotaAndRecordsRuntimeUsage() {
        BacktestQuotaService quota = mock(BacktestQuotaService.class);
        BacktestResourceUsageRepository usage = mock(BacktestResourceUsageRepository.class);
        service = new BacktestEventService(events, runs, new ObjectMapper(), null, quota, usage);
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.CANCELLING, 80)));
        when(events.insertIfAbsent(any(BacktestEvent.class))).thenReturn(true);
        when(runs.updateStatus(anyString(), any(), any(), anyInt(), anyString())).thenReturn(true);

        service.accept("bt_1", event(5, "cancelled", Map.of("progress", 100,
                "runtime", Map.of("cpuSeconds", "2.5", "durationMs", 1000))));

        verify(runs).updateStatus("bt_1", BacktestRunStatus.CANCELLING, BacktestRunStatus.CANCELLED, 100, "cancelled");
        verify(quota).release("usr_1", "bt_1");
        verify(usage).upsert(argThat(value -> value.cpuSeconds().doubleValue() == 2.5 && value.durationMs() == 1000L));
    }

    @Test
    void losesTheTransitionRaceAndSkipsTheSideEffects() {
        // 另一条事件先把运行推到了终态：本次条件更新影响 0 行，不能重复退款/释放配额。
        PointsLedgerRepository points = mock(PointsLedgerRepository.class);
        BacktestQuotaService quota = mock(BacktestQuotaService.class);
        service = new BacktestEventService(events, runs, new ObjectMapper(), points, quota, null);
        when(runs.findByIdForUpdate("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.RUNNING, 35)));
        when(events.insertIfAbsent(any(BacktestEvent.class))).thenReturn(true);
        when(runs.updateStatus(anyString(), any(), any(), anyInt(), anyString())).thenReturn(false);

        BacktestEventAcceptance result = service.accept("bt_1", event(4, "failed", Map.of("progress", 100)));

        assertThat(result.duplicate()).isFalse();
        verify(points, never()).refund(anyString(), anyString(), anyString());
        verify(quota, never()).release(anyString(), anyString());
        verify(runs, never()).recordErrorCode(anyString(), anyString());
    }

    private static BacktestEvent event(long sequence, String type, Map<String, Object> payload) {
        return new BacktestEvent("evt_" + sequence, "bt_1", sequence,
                OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC), type, payload,
                BacktestEventPayloadChecksum.sha256(new ObjectMapper(), payload));
    }

    private static BacktestRunSnapshot snapshot(BacktestRunStatus status, int progress) {
        return new BacktestRunSnapshot("bt_1", "usr_1", "sv_1", status, progress,
                status.name().toLowerCase(), "idem-123", Map.of(),
                OffsetDateTime.of(2026, 8, 13, 9, 0, 0, 0, ZoneOffset.UTC));
    }
}
