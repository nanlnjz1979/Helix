package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DatasetAuthorizationCheckerTest {
    @Test
    void permitsDirectUserAuthorization() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        EntitlementQueryService entitlements = entitlements("RESEARCHER");
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(true);

        DatasetAuthorizationChecker checker = new JdbcDatasetAuthorizationChecker(jdbc, entitlements);

        assertDoesNotThrow(() -> checker.requireAccess("usr_1", "cn-stock-daily", "2026-08-11"));
    }

    @Test
    void permitsCategoryAuthorization() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        EntitlementQueryService entitlements = entitlements("RESEARCHER");
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(true);

        DatasetAuthorizationChecker checker = new JdbcDatasetAuthorizationChecker(jdbc, entitlements);

        assertDoesNotThrow(() -> checker.requireAccess("usr_1", "cn-stock-daily", "2026-08-11"));
    }

    @Test
    void rejectsExpiredOrMissingAuthorization() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        EntitlementQueryService entitlements = entitlements("RESEARCHER");
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(false);

        DatasetAuthorizationChecker checker = new JdbcDatasetAuthorizationChecker(jdbc, entitlements);

        assertThrows(DatasetAuthorizationDeniedException.class,
                () -> checker.requireAccess("usr_1", "cn-stock-daily", "2026-08-11"));
    }

    private static EntitlementQueryService entitlements(String categoryCode) {
        EntitlementQueryService service = mock(EntitlementQueryService.class);
        when(service.getEntitlements("usr_1")).thenReturn(new EntitlementSummary(
                categoryCode, "研究员", 1, List.of(), Map.of(), Map.of(), List.of()));
        return service;
    }
}
