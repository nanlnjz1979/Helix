package com.helix.quant.backtest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BacktestQualityControllerTest {
    private MockMvc mockMvc;
    private BacktestQualityService service;
    private com.helix.quant.entitlement.PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(BacktestQualityService.class);
        permissions = mock(com.helix.quant.entitlement.PermissionChecker.class);
        doNothing().when(permissions).requirePermission(anyString(), anyString());
        mockMvc = MockMvcBuilders.standaloneSetup(new BacktestQualityController(service, true, permissions))
                .setControllerAdvice(new BacktestExceptionHandler(), new com.helix.quant.system.AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void returnsQualityReportForDevelopmentUser() throws Exception {
        when(service.getForOwner("bt_1", "usr_1")).thenReturn(Optional.of(
                new BacktestQualityReport("bt_1", "succeeded", "passed_with_warnings", 1, 1, 0,
                        "2026.08", "sha256:manifest", List.of(new BacktestQualityAlert(
                        "MISSING_DAYS", "warning", "缺失交易日", "影响覆盖率", List.of(), List.of("2026-08-01"))))));

        mockMvc.perform(get("/api/v1/backtests/bt_1/quality").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qualityStatus").value("passed_with_warnings"))
                .andExpect(jsonPath("$.alerts[0].code").value("MISSING_DAYS"));
    }

    @Test
    void returnsAcceptedWhenQualityIsNotPersisted() throws Exception {
        when(service.getForOwner("bt_1", "usr_1")).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/backtests/bt_1/quality").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("persisting"));
    }

    @Test
    void rejectsWithoutPermission() throws Exception {
        doThrow(new com.helix.quant.entitlement.PermissionDeniedException("BACKTEST_READ"))
                .when(permissions).requirePermission("usr_1", "BACKTEST_READ");

        mockMvc.perform(get("/api/v1/backtests/bt_1/quality").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isForbidden());
    }
}
