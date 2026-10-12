package com.helix.quant.simulator;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 资金账户的划拨/结算/聚合口径测试。 */
class SimulatorCapitalServiceTest {
    private static final BigDecimal INITIAL = new BigDecimal("10000000");

    private final SimulatorCapitalAccountRepository accounts = mock(SimulatorCapitalAccountRepository.class);
    private final SimulatorSessionRepository sessions = mock(SimulatorSessionRepository.class);
    private final SimulatorLedgerRepository ledger = mock(SimulatorLedgerRepository.class);

    private SimulatorCapitalService service() {
        return new SimulatorCapitalService(accounts, sessions, ledger);
    }

    private SimulatorCapitalAccount account(String cash, String realized) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return new SimulatorCapitalAccount("owner-1", INITIAL, new BigDecimal(cash), new BigDecimal(realized), now, now);
    }

    @Test
    void allocateDeductsFromBalanceAndRecordsLedger() {
        when(accounts.findByUserForUpdate("owner-1")).thenReturn(Optional.of(account("10000000", "0")));

        service().allocate("owner-1", "sims_1", new BigDecimal("2000000"));

        verify(accounts).updateBalances("owner-1", new BigDecimal("8000000"), new BigDecimal("0"));
        verify(accounts).appendLedger(any(SimulatorCapitalLedgerEntry.class));
    }

    @Test
    void allocateRejectsAmountAboveAvailableBalance() {
        when(accounts.findByUserForUpdate("owner-1")).thenReturn(Optional.of(account("1000000", "0")));

        assertThatThrownBy(() -> service().allocate("owner-1", "sims_1", new BigDecimal("2000000")))
                .isInstanceOf(SimulatorValidationException.class)
                .hasMessageContaining("可用资金不足");
        verify(accounts, never()).updateBalances(any(), any(), any());
    }

    @Test
    void allocateRejectsNonPositiveAmount() {
        assertThatThrownBy(() -> service().allocate("owner-1", "sims_1", BigDecimal.ZERO))
                .isInstanceOf(SimulatorValidationException.class);
        verify(accounts, never()).appendLedger(any(SimulatorCapitalLedgerEntry.class));
    }

    @Test
    void settleReturnsValueAndBooksRealizedPnl() {
        when(accounts.findByUserForUpdate("owner-1")).thenReturn(Optional.of(account("8000000", "0")));

        service().settle("owner-1", "sims_1", new BigDecimal("2000000"), new BigDecimal("2500000"));

        verify(accounts).updateBalances("owner-1", new BigDecimal("10500000"), new BigDecimal("500000"));
        verify(accounts).appendLedger(any(SimulatorCapitalLedgerEntry.class));
    }

    @Test
    void summaryAggregatesActiveValueAndRealizedPnl() {
        when(accounts.findByUser("owner-1")).thenReturn(Optional.of(account("8000000", "500000")));
        when(accounts.latestSettleValues("owner-1")).thenReturn(Map.of());
        when(sessions.listByOwner("owner-1", 200)).thenReturn(List.of(
                session("sims_run", "RUNNING", "2000000"),
                session("sims_stop", "STOPPED", "1000000")));
        when(ledger.findLatestEquityTotalValue("sims_run")).thenReturn(Optional.of(new BigDecimal("2200000")));

        SimulatorCapitalSummary summary = service().summary("owner-1");

        // 总资产 = 未划拨 800 万 + 运行中会话最新市值 220 万 = 1020 万；总收益 = 1020 万 − 1000 万 = 20 万
        assertThat(summary.totalAssets()).isEqualByComparingTo(new BigDecimal("10200000"));
        assertThat(summary.totalPnl()).isEqualByComparingTo(new BigDecimal("200000"));
        assertThat(summary.allocated()).isEqualByComparingTo(new BigDecimal("2000000"));
        assertThat(summary.activeValue()).isEqualByComparingTo(new BigDecimal("2200000"));
        assertThat(summary.realizedPnl()).isEqualByComparingTo(new BigDecimal("500000"));
        assertThat(summary.sessions()).hasSize(2);
    }

    @Test
    void equityCurveCombinesLedgerCashAndSessionNav() {
        OffsetDateTime allocateAt = OffsetDateTime.of(2026, 10, 1, 4, 0, 0, 0, ZoneOffset.UTC);
        when(accounts.findByUser("owner-1")).thenReturn(Optional.of(account("8000000", "0")));
        when(accounts.latestSettleValues("owner-1")).thenReturn(Map.of());
        when(accounts.listLedger("owner-1", 500)).thenReturn(List.of(
                new SimulatorCapitalLedgerEntry("cap_1", "owner-1", "sims_run", "ALLOCATE",
                        new BigDecimal("2000000"), new BigDecimal("8000000"), "划拨", allocateAt)));
        when(sessions.listByOwner("owner-1", 200)).thenReturn(List.of(
                session("sims_run", "RUNNING", "2000000", LocalDate.of(2026, 9, 30))));
        when(ledger.findLatestEquityTotalValue("sims_run")).thenReturn(Optional.of(new BigDecimal("2200000")));
        when(ledger.listEquityCurve("sims_run")).thenReturn(List.of(
                Map.of("tradeDate", "2026-10-02", "totalValue", new BigDecimal("2100000")),
                Map.of("tradeDate", "2026-10-03", "totalValue", new BigDecimal("2200000"))));

        SimulatorCapitalEquityCurve curve = service().equityCurve("owner-1", 90);

        assertThat(curve.days()).isEqualTo(90);
        assertThat(curve.points()).isNotEmpty();
        assertThat(curve.points().get(curve.points().size() - 1).totalAssets())
                .isEqualByComparingTo(new BigDecimal("10200000"));
        assertThat(curve.points().stream().anyMatch(point -> "2026-10-02".equals(point.date())
                && point.totalAssets().compareTo(new BigDecimal("10100000")) == 0)).isTrue();
    }

    @Test
    void equityCurveReturnsBaselineWhenNoEvents() {
        when(accounts.findByUser("owner-1")).thenReturn(Optional.of(account("10000000", "0")));
        when(accounts.latestSettleValues("owner-1")).thenReturn(Map.of());
        when(accounts.listLedger("owner-1", 500)).thenReturn(List.of());
        when(sessions.listByOwner("owner-1", 200)).thenReturn(List.of());

        SimulatorCapitalEquityCurve curve = service().equityCurve("owner-1", 30);

        assertThat(curve.points()).hasSize(2);
        assertThat(curve.points().get(0).totalAssets()).isEqualByComparingTo(INITIAL);
        assertThat(curve.points().get(1).totalAssets()).isEqualByComparingTo(INITIAL);
    }

    @Test
    void backfillRecordsMissingAllocateAndSettleAndRebalances() {
        when(accounts.findByUser("owner-1")).thenReturn(Optional.of(account("10000000", "0")));
        when(accounts.ledgerEntryTypesBySession("owner-1")).thenReturn(Map.of());
        when(sessions.listByOwner("owner-1", 200)).thenReturn(List.of(
                session("sims_run", "RUNNING", "2000000"),
                session("sims_stop", "STOPPED", "1000000")));
        when(ledger.findLatestEquityTotalValue("sims_stop")).thenReturn(Optional.of(new BigDecimal("1100000")));

        SimulatorCapitalBackfillResult result = service().backfillLedger("owner-1", false);

        // 余额 1000 万 − 划拨 200 万 − 划拨 100 万 + 结算 110 万 = 810 万；已实现盈亏 = 110 万 − 100 万
        assertThat(result.allocatedCount()).isEqualTo(2);
        assertThat(result.settledCount()).isEqualTo(1);
        assertThat(result.cashBalanceAfter()).isEqualByComparingTo(new BigDecimal("8100000"));
        assertThat(result.realizedPnlAfter()).isEqualByComparingTo(new BigDecimal("100000"));
        verify(accounts, times(3)).appendLedger(any(SimulatorCapitalLedgerEntry.class));
        verify(accounts).updateBalances("owner-1", new BigDecimal("8100000"), new BigDecimal("100000"));
    }

    @Test
    void backfillFallsBackToStartupCapitalWhenAStoppedSessionHasNoNav() {
        when(accounts.findByUser("owner-1")).thenReturn(Optional.of(account("10000000", "0")));
        when(accounts.ledgerEntryTypesBySession("owner-1")).thenReturn(Map.of());
        when(sessions.listByOwner("owner-1", 200)).thenReturn(List.of(
                session("sims_stop", "STOPPED", "1000000")));
        when(ledger.findLatestEquityTotalValue("sims_stop")).thenReturn(Optional.empty());

        SimulatorCapitalBackfillResult result = service().backfillLedger("owner-1", false);

        assertThat(result.cashBalanceAfter()).isEqualByComparingTo(new BigDecimal("10000000"));
        assertThat(result.realizedPnlAfter()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void backfillIsIdempotentForSessionsThatAlreadyHaveEntries() {
        when(accounts.findByUser("owner-1")).thenReturn(Optional.of(account("8000000", "0")));
        when(accounts.ledgerEntryTypesBySession("owner-1"))
                .thenReturn(Map.of("sims_run", java.util.Set.of("ALLOCATE")));
        when(sessions.listByOwner("owner-1", 200)).thenReturn(List.of(
                session("sims_run", "RUNNING", "2000000")));

        SimulatorCapitalBackfillResult result = service().backfillLedger("owner-1", false);

        assertThat(result.isEmpty()).isTrue();
        verify(accounts, never()).appendLedger(any(SimulatorCapitalLedgerEntry.class));
        verify(accounts, never()).updateBalances(any(), any(), any());
    }

    @Test
    void backfillDryRunComputesTheGapWithoutPersisting() {
        when(accounts.findByUser("owner-1")).thenReturn(Optional.of(account("10000000", "0")));
        when(accounts.ledgerEntryTypesBySession("owner-1")).thenReturn(Map.of());
        when(sessions.listByOwner("owner-1", 200)).thenReturn(List.of(
                session("sims_run", "RUNNING", "2000000")));

        SimulatorCapitalBackfillResult result = service().backfillLedger("owner-1", true);

        assertThat(result.dryRun()).isTrue();
        assertThat(result.allocatedCount()).isEqualTo(1);
        assertThat(result.cashBalanceAfter()).isEqualByComparingTo(new BigDecimal("8000000"));
        assertThat(result.cashBalanceBefore()).isEqualByComparingTo(new BigDecimal("10000000"));
        verify(accounts, never()).appendLedger(any(SimulatorCapitalLedgerEntry.class));
        verify(accounts, never()).updateBalances(any(), any(), any());
    }

    private SimulatorSessionRecord session(String id, String status, String capital) {
        return session(id, status, capital, LocalDate.of(2026, 10, 8));
    }

    private SimulatorSessionRecord session(String id, String status, String capital, LocalDate startDate) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return new SimulatorSessionRecord(id, "owner-1", "sv-1", "bt_1", status,
                "qwesdk_callback_v1", Map.of(), List.of(), Map.of(), Map.of(), "code", "sha256:x",
                new BigDecimal(capital), startDate, null, Map.of(), 0,
                "1.0.14", "sim-agreement-v1", now, now, null, null, null);
    }
}
