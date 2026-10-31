package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class BacktestQuotaServiceTest {
    @Test
    void reservesAndReleasesWithinConcurrentAndDailyLimits() {
        EntitlementQueryService entitlements = mock(EntitlementQueryService.class);
        BacktestQuotaRepository repository = mock(BacktestQuotaRepository.class);
        when(entitlements.getEntitlements("usr_1")).thenReturn(summary(2, 3));
        when(repository.reserve("usr_1", "bt_1", 2L, 3L, LocalDate.now(java.time.ZoneOffset.UTC)))
                .thenReturn(new BacktestQuotaReservation("bt_1", LocalDate.now(java.time.ZoneOffset.UTC), 2, 3, 1, 1));

        BacktestQuotaService service = new BacktestQuotaService(entitlements, repository);
        BacktestQuotaReservation reservation = service.reserve("usr_1", "bt_1");
        service.release("usr_1", "bt_1");

        assertThat(reservation.concurrentUsed()).isEqualTo(1);
        verify(repository).release("usr_1", "bt_1");
    }

    @Test
    void rejectsWhenConcurrentLimitIsReached() {
        EntitlementQueryService entitlements = mock(EntitlementQueryService.class);
        BacktestQuotaRepository repository = mock(BacktestQuotaRepository.class);
        when(entitlements.getEntitlements("usr_1")).thenReturn(summary(1, 3));
        when(repository.reserve(anyString(), anyString(), eq(1L), eq(3L), any(LocalDate.class)))
                .thenThrow(new EntitlementQuotaExceededException("maxConcurrentBacktests", 1, 1));

        BacktestQuotaService service = new BacktestQuotaService(entitlements, repository);

        assertThatThrownBy(() -> service.reserve("usr_1", "bt_2"))
                .isInstanceOf(EntitlementQuotaExceededException.class)
                .hasMessageContaining("并发");
    }

    @Test
    void treatsMissingLimitsAsUnlimited() {
        EntitlementQueryService entitlements = mock(EntitlementQueryService.class);
        BacktestQuotaRepository repository = mock(BacktestQuotaRepository.class);
        when(entitlements.getEntitlements("usr_1")).thenReturn(summary(null, null));
        when(repository.reserve("usr_1", "bt_1", null, null, LocalDate.now(java.time.ZoneOffset.UTC)))
                .thenReturn(new BacktestQuotaReservation("bt_1", LocalDate.now(java.time.ZoneOffset.UTC), null, null, 1, 1));

        new BacktestQuotaService(entitlements, repository).reserve("usr_1", "bt_1");

        verify(repository).reserve("usr_1", "bt_1", null, null, LocalDate.now(java.time.ZoneOffset.UTC));
    }

    @Test
    void preflightRejectsDailyLimitWithoutReserving() {
        EntitlementQueryService entitlements = mock(EntitlementQueryService.class);
        BacktestQuotaRepository repository = mock(BacktestQuotaRepository.class);
        LocalDate today = LocalDate.now(java.time.ZoneOffset.UTC);
        when(entitlements.getEntitlements("usr_1")).thenReturn(summary(3, 20));
        when(repository.usage("usr_1", today))
                .thenReturn(new BacktestQuotaUsage("usr_1", today, 1, 20));

        BacktestQuotaService service = new BacktestQuotaService(entitlements, repository);

        assertThatThrownBy(() -> service.requireAvailable("usr_1"))
                .isInstanceOf(EntitlementQuotaExceededException.class)
                .hasMessageContaining("今日")
                .satisfies(error -> assertThat((EntitlementQuotaExceededException) error)
                        .extracting(EntitlementQuotaExceededException::limitName,
                                EntitlementQuotaExceededException::limitValue,
                                EntitlementQuotaExceededException::usedValue)
                        .containsExactly("maxDailyBacktests", 20L, 20L));
        verify(repository, never()).reserve(anyString(), anyString(), anyLong(), anyLong(), any());
    }

    @Test
    void preflightRejectsConcurrentLimitWithoutReserving() {
        EntitlementQueryService entitlements = mock(EntitlementQueryService.class);
        BacktestQuotaRepository repository = mock(BacktestQuotaRepository.class);
        LocalDate today = LocalDate.now(java.time.ZoneOffset.UTC);
        when(entitlements.getEntitlements("usr_1")).thenReturn(summary(2, 20));
        when(repository.usage("usr_1", today))
                .thenReturn(new BacktestQuotaUsage("usr_1", today, 2, 3));

        BacktestQuotaService service = new BacktestQuotaService(entitlements, repository);

        assertThatThrownBy(() -> service.requireAvailable("usr_1"))
                .isInstanceOf(EntitlementQuotaExceededException.class)
                .hasMessageContaining("并发");
        verify(repository, never()).reserve(anyString(), anyString(), anyLong(), anyLong(), any());
    }

    private static EntitlementSummary summary(Integer concurrent, Integer daily) {
        Map<String, Object> limits = new java.util.LinkedHashMap<>();
        if (concurrent != null) limits.put("maxConcurrentBacktests", concurrent);
        if (daily != null) limits.put("maxDailyBacktests", daily);
        return new EntitlementSummary("RESEARCHER", "研究员", 1, List.of("BACKTEST_CREATE"), limits, Map.of(), List.of());
    }
}
