package com.helix.quant.backtest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class BacktestComparisonControllerTest {
    private MockMvc mockMvc;
    private BacktestComparisonService service;
    private com.helix.quant.entitlement.PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(BacktestComparisonService.class);
        permissions = mock(com.helix.quant.entitlement.PermissionChecker.class);
        doNothing().when(permissions).requirePermission(anyString(), anyString());
        mockMvc = MockMvcBuilders.standaloneSetup(new BacktestComparisonController(service, true, permissions))
                .setControllerAdvice(new BacktestExceptionHandler(),
                        new com.helix.quant.system.AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void comparesTwoRunsForDevelopmentUser() throws Exception {
        when(service.compare(eq("user-1"), any(CompareBacktestsRequest.class)))
                .thenReturn(new BacktestComparison(
                        new BacktestComparisonSide("bt_left", Map.of("totalReturn", 0.12), Map.of(), Map.of()),
                        new BacktestComparisonSide("bt_right", Map.of("totalReturn", 0.16), Map.of(), Map.of()),
                        java.util.List.of("数据集版本不同"),
                        Map.of("parameters.window", Map.of("left", 5, "right", 20)),
                        Map.of(),
                        Map.of("equityCurve", java.util.List.of())));

        mockMvc.perform(post("/api/v1/backtest-comparisons")
                        .header("X-Helix-User-Id", "user-1")
                        .contentType("application/json")
                        .content("""
                                {"leftRunId":"bt_left","rightRunId":"bt_right"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.left.runId").value("bt_left"))
                .andExpect(jsonPath("$.right.summary.totalReturn").value(0.16))
                .andExpect(jsonPath("$.comparabilityWarnings[0]").value("数据集版本不同"));
    }

    @Test
    void enforcesComparisonPermission() throws Exception {
        doThrow(new com.helix.quant.entitlement.PermissionDeniedException("BACKTEST_READ"))
                .when(permissions).requirePermission("user-1", "BACKTEST_READ");

        mockMvc.perform(post("/api/v1/backtest-comparisons")
                        .header("X-Helix-User-Id", "user-1")
                        .contentType("application/json")
                        .content("""
                                {"leftRunId":"bt_left","rightRunId":"bt_right"}
                                """))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }
}
