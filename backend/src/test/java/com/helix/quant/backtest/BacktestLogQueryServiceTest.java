package com.helix.quant.backtest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class BacktestLogQueryServiceTest {
    private BacktestRunRepository runs;
    private BacktestLogRepository logs;
    private BacktestLogQueryService service;

    @BeforeEach
    void setUp() {
        runs = mock(BacktestRunRepository.class);
        logs = mock(BacktestLogRepository.class);
        service = new BacktestLogQueryService(runs, logs);
    }

    @Test
    void returnsOwnerScopedLogsWithDefaultLimit() {
        when(runs.findByIdForOwner("bt_1", "user-1")).thenReturn(Optional.of(run()));
        BacktestLogPage expected = new BacktestLogPage(
                List.of(new BacktestLogEntry(3, occurredAt(), "info", "execute", "开始执行")),
                new com.helix.quant.strategy.PageInfo("3", true, 50, 51));
        when(logs.findPage("bt_1", null, 50)).thenReturn(expected);

        assertThat(service.list("bt_1", "user-1", null, null)).isEqualTo(expected);
        verify(logs).findPage("bt_1", null, 50);
    }

    @Test
    void validatesOwnerCursorAndLimitBeforeReadingLogs() {
        assertThatThrownBy(() -> service.list("bt_1", null, null, 50))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessage("认证主体缺失");
        assertThatThrownBy(() -> service.list("bt_1", "user-1", "-1", 50))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessage("cursor 不合法");
        assertThatThrownBy(() -> service.list("bt_1", "user-1", "not-a-number", 50))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessage("cursor 不合法");
        assertThatThrownBy(() -> service.list("bt_1", "user-1", null, 201))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessage("limit 必须在 1 到 200 之间");
        verifyNoInteractions(runs, logs);
    }

    @Test
    void rejectsLogsForRunNotOwnedByCaller() {
        when(runs.findByIdForOwner("bt_1", "other-user")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.list("bt_1", "other-user", null, 25))
                .isInstanceOf(BacktestNotFoundException.class);
        verifyNoInteractions(logs);
    }

    @Test
    void acceptsExplicitCursorAndLimit() {
        when(runs.findByIdForOwner("bt_1", "user-1")).thenReturn(Optional.of(run()));
        BacktestLogPage expected = new BacktestLogPage(List.of(),
                new com.helix.quant.strategy.PageInfo(null, false, 25, 1));
        when(logs.findPage("bt_1", "12", 25)).thenReturn(expected);

        assertThat(service.list("bt_1", "user-1", "12", 25)).isEqualTo(expected);
        verify(logs).findPage("bt_1", "12", 25);
    }

    private BacktestRunSnapshot run() {
        return new BacktestRunSnapshot("bt_1", "user-1", "sv_1", BacktestRunStatus.RUNNING,
                42, "running", "idem-123", Map.of(), occurredAt());
    }

    private OffsetDateTime occurredAt() {
        return OffsetDateTime.of(2026, 8, 15, 10, 0, 0, 0, ZoneOffset.UTC);
    }
}
