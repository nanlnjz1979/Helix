package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.entitlement.BacktestQuotaService;
import com.helix.quant.entitlement.PointsLedgerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class BacktestWatchdogServiceTest {
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-10-29T12:00:00Z");

    private BacktestRunRepository runs;
    private BacktestEventRepository events;
    private PointsLedgerRepository points;
    private BacktestQuotaService quota;
    private OutboxEventRepository outbox;
    private BacktestWatchdogService service;

    @BeforeEach
    void setUp() {
        runs = mock(BacktestRunRepository.class);
        events = mock(BacktestEventRepository.class);
        points = mock(PointsLedgerRepository.class);
        quota = mock(BacktestQuotaService.class);
        outbox = mock(OutboxEventRepository.class);
        service = new BacktestWatchdogService(runs, events, points, quota, outbox,
                new ObjectMapper().findAndRegisterModules(), properties());
    }

    @Test
    void timesOutStaleQueuedRunAndCommitsTerminalSideEffects() {
        BacktestRunStatus status = BacktestRunStatus.QUEUED;
        when(runs.findWatchdogContextForUpdate("bt_1")).thenReturn(Optional.of(context(
                status, NOW.minusMinutes(16), NOW.minusMinutes(16), 3600)));
        when(runs.markWatchdogTerminal("bt_1", status, BacktestRunStatus.TIMED_OUT,
                100, "watchdog_timeout", "EXECUTION_WATCHDOG_TIMEOUT")).thenReturn(true);
        when(events.nextSequence("bt_1")).thenReturn(7L);
        when(events.insertIfAbsent(any(BacktestEvent.class))).thenReturn(true);
        when(runs.findCeleryTaskId("bt_1")).thenReturn(Optional.of("task-1"));

        assertThat(service.recover("bt_1", NOW)).isTrue();

        verify(runs).markWatchdogTerminal("bt_1", status, BacktestRunStatus.TIMED_OUT,
                100, "watchdog_timeout", "EXECUTION_WATCHDOG_TIMEOUT");
        verify(points).refund("usr_1", "bt_1", "execution_timeout");
        verify(quota).release("usr_1", "bt_1");
        verify(outbox).insert(argThat(event -> "BACKTEST_CANCEL_REQUESTED".equals(event.eventType())
                && "task-1".equals(event.payload().get("celeryTaskId"))));
        ArgumentCaptor<BacktestEvent> event = ArgumentCaptor.forClass(BacktestEvent.class);
        verify(events).insertIfAbsent(event.capture());
        assertThat(event.getValue().type()).isEqualTo("timed_out");
        assertThat(event.getValue().sequence()).isEqualTo(7L);
    }

    @Test
    void leavesQueuedRunAloneWhileItsTimeoutHasNotExpired() {
        BacktestRunStatus status = BacktestRunStatus.QUEUED;
        when(runs.findWatchdogContextForUpdate("bt_1")).thenReturn(Optional.of(context(
                status, NOW.minusMinutes(14), NOW.minusMinutes(14), 3600)));

        assertThat(service.recover("bt_1", NOW)).isFalse();

        verify(runs, never()).markWatchdogTerminal(anyString(), any(), any(), anyInt(), anyString(), anyString());
        verifyNoInteractions(points, quota, outbox);
    }

    @Test
    void runningTimeoutUsesFrozenWallLimitAndDoesNotExtendFromProgressHeartbeat() {
        BacktestRunStatus status = BacktestRunStatus.RUNNING;
        when(runs.findWatchdogContextForUpdate("bt_1")).thenReturn(Optional.of(context(
                status, NOW.minusSeconds(30), NOW.minusHours(2), 3600)));
        when(runs.markWatchdogTerminal("bt_1", status, BacktestRunStatus.TIMED_OUT,
                100, "watchdog_timeout", "EXECUTION_WATCHDOG_TIMEOUT")).thenReturn(true);

        assertThat(service.recover("bt_1", NOW)).isTrue();
    }

    @Test
    void cancellationTimeoutFailsRunBecauseCancellingCannotBecomeTimedOut() {
        BacktestRunStatus status = BacktestRunStatus.CANCELLING;
        when(runs.findWatchdogContextForUpdate("bt_1")).thenReturn(Optional.of(context(
                status, NOW.minusMinutes(11), NOW.minusMinutes(11), 3600)));
        when(runs.markWatchdogTerminal("bt_1", status, BacktestRunStatus.FAILED,
                100, "cancellation_timeout", "CANCELLATION_WATCHDOG_TIMEOUT")).thenReturn(true);
        when(events.nextSequence("bt_1")).thenReturn(8L);
        when(events.insertIfAbsent(any(BacktestEvent.class))).thenReturn(true);

        assertThat(service.recover("bt_1", NOW)).isTrue();

        verify(points).refund("usr_1", "bt_1", "cancellation_timeout");
        verify(quota).release("usr_1", "bt_1");
    }

    @Test
    void skipsSideEffectsWhenAnotherWorkerWinsTheTerminalTransition() {
        BacktestRunStatus status = BacktestRunStatus.PERSISTING;
        when(runs.findWatchdogContextForUpdate("bt_1")).thenReturn(Optional.of(context(
                status, NOW.minusMinutes(20), NOW.minusHours(2), 3600)));
        when(runs.markWatchdogTerminal(anyString(), any(), any(), anyInt(), anyString(), anyString())).thenReturn(false);

        assertThat(service.recover("bt_1", NOW)).isFalse();

        verifyNoInteractions(points, quota, outbox, events);
    }

    @Test
    void neverTouchesTerminalRun() {
        when(runs.findWatchdogContextForUpdate("bt_1")).thenReturn(Optional.of(context(
                BacktestRunStatus.SUCCEEDED, NOW.minusDays(1), NOW.minusDays(1), 3600)));

        assertThat(service.recover("bt_1", NOW)).isFalse();

        verify(runs, never()).markWatchdogTerminal(anyString(), any(), any(), anyInt(), anyString(), anyString());
        verifyNoInteractions(points, quota, outbox, events);
    }

    private static BacktestWatchdogProperties properties() {
        return new BacktestWatchdogProperties(true, 100, Duration.ofMinutes(15),
                Duration.ofMinutes(10), Duration.ofMinutes(5));
    }

    private static BacktestWatchdogContext context(BacktestRunStatus status,
                                                   OffsetDateTime lastActivity,
                                                   OffsetDateTime executionStarted,
                                                   long wallSeconds) {
        BacktestRunSnapshot run = new BacktestRunSnapshot("bt_1", "usr_1", "sv_1", status,
                status == BacktestRunStatus.QUEUED ? 0 : 40, status.name().toLowerCase(),
                "idem-1", Map.of("limits", Map.of("wallSeconds", wallSeconds)),
                OffsetDateTime.of(2026, 10, 29, 9, 0, 0, 0, ZoneOffset.UTC));
        return new BacktestWatchdogContext(run, lastActivity, executionStarted, wallSeconds);
    }
}
