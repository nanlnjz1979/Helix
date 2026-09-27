package com.helix.quant.backtest;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BacktestCancellationServiceTest {
    @Test
    void transitionsRunningRunToCancellingAndWritesOutboxOnce() {
        BacktestRunRepository runs = mock(BacktestRunRepository.class);
        OutboxEventRepository outbox = mock(OutboxEventRepository.class);
        BacktestRunSnapshot running = snapshot(BacktestRunStatus.RUNNING);
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(running));
        when(runs.markCancelling("bt_1", "usr_1")).thenReturn(true);
        when(runs.findById("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.CANCELLING)));

        BacktestRunResponse response = new BacktestCancellationService(runs, outbox)
                .cancel("usr_1", "bt_1");

        assertThat(response.status()).isEqualTo(BacktestRunStatus.CANCELLING);
        verify(outbox).insert(argThat(event -> event.eventType().equals("BACKTEST_CANCEL_REQUESTED")));
    }

    @Test
    void rejectsCancelAfterTerminalState() {
        BacktestRunRepository runs = mock(BacktestRunRepository.class);
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.SUCCEEDED)));

        assertThatThrownBy(() -> new BacktestCancellationService(runs, mock(OutboxEventRepository.class))
                .cancel("usr_1", "bt_1"))
                .isInstanceOf(BacktestCancellationConflictException.class);
    }

    private static BacktestRunSnapshot snapshot(BacktestRunStatus status) {
        return new BacktestRunSnapshot("bt_1", "usr_1", "sv_1", status, 50,
                status.name().toLowerCase(), "idem-123", Map.of(), OffsetDateTime.now());
    }
}
