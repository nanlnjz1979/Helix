package com.helix.quant.backtest;

import com.helix.quant.entitlement.PermissionChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BacktestResourceUsageControllerTest {
    private MockMvc mockMvc;
    private BacktestResourceUsageRepository repository;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        repository = mock(BacktestResourceUsageRepository.class);
        permissions = mock(PermissionChecker.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new BacktestResourceUsageController(repository, true, permissions)).build();
    }

    @Test
    void returnsOwnerResourceUsage() throws Exception {
        when(repository.findForOwner("usr_1", "bt_1")).thenReturn(Optional.of(new BacktestResourceUsage(
                "bt_1", "usr_1", new BigDecimal("12.5"), 1024L, 8000L, 4096L,
                "1.0.3", "sha256:image", OffsetDateTime.now())));

        mockMvc.perform(get("/api/v1/backtests/bt_1/usage").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cpuSeconds").value(12.5))
                .andExpect(jsonPath("$.peakMemoryBytes").value(1024));
        verify(permissions).requirePermission("usr_1", "BACKTEST_READ");
    }

    @Test
    void returnsEmptyUsageForOwnerWhenWorkerHasNotReportedIt() throws Exception {
        when(repository.findForOwner("usr_1", "bt_1")).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/backtests/bt_1/usage").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runId").value("bt_1"))
                .andExpect(jsonPath("$.cpuSeconds").isEmpty())
                .andExpect(jsonPath("$.peakMemoryBytes").isEmpty())
                .andExpect(jsonPath("$.durationMs").isEmpty())
                .andExpect(jsonPath("$.outputBytes").isEmpty())
                .andExpect(jsonPath("$.sdkVersion").isEmpty())
                .andExpect(jsonPath("$.workerImageDigest").isEmpty());
    }
}
