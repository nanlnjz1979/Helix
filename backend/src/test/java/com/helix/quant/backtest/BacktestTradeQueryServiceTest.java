package com.helix.quant.backtest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class BacktestTradeQueryServiceTest {
    private BacktestRunRepository runs;
    private BacktestTradeRepository trades;
    private BacktestTradeQueryService service;

    @BeforeEach
    void setUp() {
        runs = mock(BacktestRunRepository.class);
        trades = mock(BacktestTradeRepository.class);
        service = new BacktestTradeQueryService(runs, trades);
    }

    @Test
    void returnsOwnerScopedStableTradePage() {
        when(runs.findByIdForOwner("bt_1", "user-1")).thenReturn(Optional.of(run()));
        BacktestTrade item = new BacktestTrade("tr_1", OffsetDateTime.of(2024, 1, 2, 9, 30, 0, 0, ZoneOffset.ofHours(8)),
                "000001.SZ", "平安银行", "buy", "open", new BigDecimal("100"),
                new BigDecimal("10.25"), new BigDecimal("1025"), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, new BigDecimal("-1025"), null);
        when(trades.findPage("bt_1", "user-1", null, 50, null, null, null))
                .thenReturn(new BacktestTradePage(List.of(item), "eyJvZmZzZXQiOjF9", true));

        BacktestTradePage page = service.list("bt_1", "user-1", null, 50, null, null, null);

        assertThat(page.items()).containsExactly(item);
        assertThat(page.nextCursor()).isEqualTo("eyJvZmZzZXQiOjF9");
        assertThat(page.hasNext()).isTrue();
    }

    @Test
    void passesTheExecutionDateToTheTradePage() {
        when(runs.findByIdForOwner("bt_1", "user-1")).thenReturn(Optional.of(run()));
        when(trades.findPage("bt_1", "user-1", null, 50, null, null, LocalDate.of(2024, 1, 3)))
                .thenReturn(new BacktestTradePage(List.of(), null, false));

        service.list("bt_1", "user-1", null, null, null, null, LocalDate.of(2024, 1, 3));

        verify(trades).findPage("bt_1", "user-1", null, 50, null, null, LocalDate.of(2024, 1, 3));
    }

    @Test
    void rejectsPageSizeOutsideContract() {
        assertThatThrownBy(() -> service.list("bt_1", "user-1", null, 0, null, null, null))
                .isInstanceOf(BacktestValidationException.class);
        verifyNoInteractions(trades);
    }

    private BacktestRunSnapshot run() {
        return new BacktestRunSnapshot("bt_1", "user-1", "sv_1", BacktestRunStatus.SUCCEEDED,
                100, "result_persisted", "idem-123", java.util.Map.of(),
                OffsetDateTime.now(ZoneOffset.UTC));
    }
}
