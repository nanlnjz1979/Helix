package com.helix.quant.backtest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

class BacktestReportControllerTest {
    private MockMvc mockMvc;
    private BacktestReportService service;
    private com.helix.quant.entitlement.PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(BacktestReportService.class);
        permissions = mock(com.helix.quant.entitlement.PermissionChecker.class);
        doNothing().when(permissions).requirePermission(anyString(), anyString());
        mockMvc = MockMvcBuilders.standaloneSetup(new BacktestReportController(service, true, permissions))
                .setControllerAdvice(new BacktestExceptionHandler(),
                        new com.helix.quant.system.AuthorizationExceptionHandler()).build();
    }

    @Test
    void createsReportForDevelopmentUser() throws Exception {
        when(service.generate("bt_1", "usr_1")).thenReturn(report());
        mockMvc.perform(post("/api/v1/backtests/bt_1/report").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerId").doesNotExist());
    }

    @Test
    void readsPendingReportAsAccepted() throws Exception {
        when(service.getForOwner("bt_1", "usr_1")).thenReturn(Optional.empty());
        mockMvc.perform(get("/api/v1/backtests/bt_1/report").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isAccepted());
    }

    @Test
    void rejectsReportWithoutPermission() throws Exception {
        doThrow(new com.helix.quant.entitlement.PermissionDeniedException("BACKTEST_READ"))
                .when(permissions).requirePermission("usr_1", "BACKTEST_READ");
        mockMvc.perform(get("/api/v1/backtests/bt_1/report").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isForbidden());
    }

    private BacktestReport report() {
        return new BacktestReport("rp_1", "bt_1", "usr_1", "html", BacktestReportStatus.READY,
                "<html>report</html>", "sha256:x", null, OffsetDateTime.now());
    }
}
