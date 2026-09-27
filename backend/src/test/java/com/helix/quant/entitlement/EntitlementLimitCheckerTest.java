package com.helix.quant.entitlement;

import com.helix.quant.backtest.CreateBacktestRequest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EntitlementLimitCheckerTest {
    @Test
    void rejectsDateRangeLongerThanEffectiveLimit() {
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        when(query.getEntitlements("usr_1")).thenReturn(new EntitlementSummary(
                "STRATEGY_USER", "一般用户", 1, List.of("BACKTEST_CREATE"),
                Map.of("maxDateRangeDays", 30), Map.of(), List.of()));

        CreateBacktestRequest request = request(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 2, 1));

        assertThrows(EntitlementLimitExceededException.class,
                () -> new EntitlementLimitChecker(query).check("usr_1", request));
    }

    @Test
    void allowsRangeWithinEffectiveLimit() {
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        when(query.getEntitlements("usr_1")).thenReturn(new EntitlementSummary(
                "STRATEGY_USER", "一般用户", 1, List.of("BACKTEST_CREATE"),
                Map.of("maxDateRangeDays", 30), Map.of(), List.of()));

        assertDoesNotThrow(() -> new EntitlementLimitChecker(query)
                .check("usr_1", request(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 30))));
    }

    private static CreateBacktestRequest request(LocalDate start, LocalDate end) {
        return new CreateBacktestRequest("sv_1", Map.of(),
                new CreateBacktestRequest.Dataset("data", "v1", "sha256:manifest", "前复权"),
                new CreateBacktestRequest.DateRange(start, end), new BigDecimal("100"),
                "000300.SH", null, null);
    }
}
