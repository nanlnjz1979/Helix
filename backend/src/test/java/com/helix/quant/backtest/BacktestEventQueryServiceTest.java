package com.helix.quant.backtest;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class BacktestEventQueryServiceTest {
    @Test
    void returnsSnapshotAndOnlyEventsAfterResumeSequenceForOwner() {
        BacktestEventRepository events = mock(BacktestEventRepository.class);
        BacktestRunRepository runs = mock(BacktestRunRepository.class);
        var snapshot = new BacktestRunSnapshot("bt_1", "usr_1", "sv_1", BacktestRunStatus.RUNNING,
                42, "running", "idem-123", Map.of(), OffsetDateTime.now());
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot));
        when(events.findAfterSequence("bt_1", 2)).thenReturn(List.of(
                new BacktestEvent("evt_3", "bt_1", 3, OffsetDateTime.now(), "progress", Map.of("progress", 42), "sha256:x")));

        var result = new BacktestEventQueryService(events, runs).replay("bt_1", "usr_1", 2);

        assertThat(result.snapshot().runId()).isEqualTo("bt_1");
        assertThat(result.events()).extracting(BacktestEvent::sequence).containsExactly(3L);
        verify(events).findAfterSequence("bt_1", 2);
    }

    @Test
    void rejectsMissingOwnerRun() {
        BacktestEventRepository events = mock(BacktestEventRepository.class);
        BacktestRunRepository runs = mock(BacktestRunRepository.class);
        when(runs.findByIdForOwner("bt_1", "usr_other")).thenReturn(Optional.empty());

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                new BacktestEventQueryService(events, runs).replay("bt_1", "usr_other", 0))
                .isInstanceOf(BacktestNotFoundException.class);
        verifyNoInteractions(events);
    }
}
