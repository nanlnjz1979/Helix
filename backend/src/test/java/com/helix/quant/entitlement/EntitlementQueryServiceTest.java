package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EntitlementQueryServiceTest {
    @Test
    void returnsZeroBalancesWhenUserHasNoPointsAccount() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), any()))
                .thenReturn(List.of());

        JdbcEntitlementQueryService service = new JdbcEntitlementQueryService(jdbc);

        PointsAccountSummary account = service.getPointsAccount("usr_1");

        assertEquals("POINT", account.currencyCode());
        assertEquals(new BigDecimal("0"), account.availableBalance());
        assertEquals(new BigDecimal("0"), account.heldBalance());
    }
}
