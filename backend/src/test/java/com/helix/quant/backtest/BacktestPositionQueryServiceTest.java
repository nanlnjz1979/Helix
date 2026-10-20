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

class BacktestPositionQueryServiceTest {
    private BacktestRunRepository runs;
    private BacktestPositionRepository positions;
    private BacktestPositionQueryService service;

    @BeforeEach
    void setUp() {
        runs = mock(BacktestRunRepository.class);
        positions = mock(BacktestPositionRepository.class);
        service = new BacktestPositionQueryService(runs, positions);
    }

    @Test
    void returnsOwnerScopedDateSnapshot() {
        when(runs.findByIdForOwner("bt_1", "user-1")).thenReturn(Optional.of(run()));
        BacktestPosition item = new BacktestPosition("000001.SZ", "平安银行", new BigDecimal("100"),
                new BigDecimal("1050"), new BigDecimal("1000"), new BigDecimal("50"), new BigDecimal("0.4"));
        BacktestPositionSnapshot snapshot = new BacktestPositionSnapshot(
                LocalDate.of(2024, 1, 2), List.of(item), null);
        when(positions.findSnapshot("bt_1", "user-1", LocalDate.of(2024, 1, 2)))
                .thenReturn(Optional.of(snapshot));

        assertThat(service.get("bt_1", "user-1", LocalDate.of(2024, 1, 2)))
                .isEqualTo(snapshot);
    }

    @Test
    void returnsCapabilityMessageWhenNoPositionOutputExists() {
        when(runs.findByIdForOwner("bt_1", "user-1")).thenReturn(Optional.of(run()));
        when(positions.findSnapshot("bt_1", "user-1", null)).thenReturn(Optional.empty());

        BacktestPositionSnapshot snapshot = service.get("bt_1", "user-1", null);

        assertThat(snapshot.items()).isEmpty();
        assertThat(snapshot.capabilityMessage()).isEqualTo("当前回测未启用持仓输出");
    }

    @Test
    void returnsEmptyBookWhenSelectedDateHasNoHoldings() {
        when(runs.findByIdForOwner("bt_1", "user-1")).thenReturn(Optional.of(run()));
        when(positions.findSnapshot("bt_1", "user-1", LocalDate.of(2024, 1, 3))).thenReturn(Optional.empty());
        when(positions.hasSnapshots("bt_1")).thenReturn(true);

        BacktestPositionSnapshot snapshot = service.get("bt_1", "user-1", LocalDate.of(2024, 1, 3));

        assertThat(snapshot.items()).isEmpty();
        assertThat(snapshot.capabilityMessage()).isNull();
    }

    @Test
    void returnsSymbolSeriesWithItsDateRange() {
        when(runs.findByIdForOwner("bt_1", "user-1")).thenReturn(Optional.of(run()));
        when(positions.findBySymbol("bt_1", "user-1", "600519")).thenReturn(List.of(
                new BacktestSymbolPosition(LocalDate.of(2024, 1, 2), new BigDecimal("100"), new BigDecimal("100000")),
                new BacktestSymbolPosition(LocalDate.of(2024, 1, 5), new BigDecimal("100"), new BigDecimal("130000"))));

        BacktestSymbolPositionSeries series = service.getSymbolSeries("bt_1", "user-1", "600519");

        assertThat(series.symbol()).isEqualTo("600519");
        // 区间取首末两条快照，前端据此知道价格线覆盖到哪一天
        assertThat(series.from()).isEqualTo(LocalDate.of(2024, 1, 2));
        assertThat(series.to()).isEqualTo(LocalDate.of(2024, 1, 5));
        assertThat(series.items()).hasSize(2);
    }

    @Test
    void returnsEmptySymbolSeriesInsteadOfFailingWhenTheSymbolWasNeverHeld() {
        when(runs.findByIdForOwner("bt_1", "user-1")).thenReturn(Optional.of(run()));
        when(positions.findBySymbol("bt_1", "user-1", "000001")).thenReturn(List.of());

        BacktestSymbolPositionSeries series = service.getSymbolSeries("bt_1", "user-1", "000001");

        // 空序列是「这只票没持有过」，不是错误：前端要靠它区分「没数据」和「请求失败」
        assertThat(series.items()).isEmpty();
        assertThat(series.from()).isNull();
        assertThat(series.to()).isNull();
    }

    @Test
    void rejectsBlankSymbol() {
        assertThatThrownBy(() -> service.getSymbolSeries("bt_1", "user-1", " "))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("symbol");
    }

    private BacktestRunSnapshot run() {        return new BacktestRunSnapshot("bt_1", "user-1", "sv_1", BacktestRunStatus.SUCCEEDED,
                100, "result_persisted", "idem-123", java.util.Map.of(),
                OffsetDateTime.now(ZoneOffset.UTC));
    }
}
