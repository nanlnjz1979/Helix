package com.helix.quant.backtest;

import com.helix.quant.entitlement.PermissionChecker;
import com.helix.quant.entitlement.PointsLedgerRepository;
import com.helix.quant.entitlement.PointsSettlement;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BacktestBillingControllerTest {
    private MockMvc mockMvc;
    private PointsLedgerRepository points;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        points = mock(PointsLedgerRepository.class);
        permissions = mock(PermissionChecker.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new BacktestBillingController(points, true, permissions))
                .setControllerAdvice(new com.helix.quant.system.AuthorizationExceptionHandler()).build();
    }

    @Test
    void returnsSettlementForOwner() throws Exception {
        when(points.findSettlement("usr_1", "bt_1")).thenReturn(Optional.of(new PointsSettlement(
                "bt_1", "pts_usr_1", "SETTLED", new BigDecimal("10"), new BigDecimal("7"),
                new BigDecimal("3"), BigDecimal.ZERO, "backtest_succeeded", "BACKTEST_SETTLE:bt_1",
                new BigDecimal("93"), new BigDecimal("0"), OffsetDateTime.now())));

        mockMvc.perform(get("/api/v1/backtests/bt_1/billing").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SETTLED"))
                .andExpect(jsonPath("$.actualPoints").value(7));
        verify(permissions).requirePermission("usr_1", "BACKTEST_READ");
    }

    @Test
    void returnsAcceptedWhenSettlementIsPending() throws Exception {
        when(points.findSettlement(anyString(), anyString())).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/backtests/bt_1/billing").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("pending"));
    }
}
