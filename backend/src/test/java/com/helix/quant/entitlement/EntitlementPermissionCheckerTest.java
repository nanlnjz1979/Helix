package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EntitlementPermissionCheckerTest {
    @Test
    void permitsPermissionFromEffectiveEntitlement() {
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        when(query.getEntitlements("usr_1")).thenReturn(new EntitlementSummary(
                "STRATEGY_USER", "一般用户", 1,
                List.of("STRATEGY_READ"), Map.of(), Map.of(), List.of()));

        PermissionChecker checker = new EntitlementPermissionChecker(query);

        assertDoesNotThrow(() -> checker.requirePermission("usr_1", "STRATEGY_READ"));
    }

    @Test
    void rejectsPermissionMissingFromEffectiveEntitlement() {
        EntitlementQueryService query = mock(EntitlementQueryService.class);
        when(query.getEntitlements("usr_1")).thenReturn(new EntitlementSummary(
                "STRATEGY_USER", "一般用户", 1,
                List.of("STRATEGY_READ"), Map.of(), Map.of(), List.of()));

        PermissionChecker checker = new EntitlementPermissionChecker(query);

        assertThrows(PermissionDeniedException.class,
                () -> checker.requirePermission("usr_1", "STRATEGY_WRITE"));
    }
}
