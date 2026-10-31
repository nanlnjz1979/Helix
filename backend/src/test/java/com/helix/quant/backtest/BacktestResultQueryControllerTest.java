package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BacktestResultQueryControllerTest {
    private MockMvc mockMvc;
    private BacktestResultService service;
    private com.helix.quant.entitlement.PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(BacktestResultService.class);
        permissions = mock(com.helix.quant.entitlement.PermissionChecker.class);
        doNothing().when(permissions).requirePermission(anyString(), anyString());
        mockMvc = MockMvcBuilders.standaloneSetup(new BacktestResultQueryController(service, true, permissions))
                .setControllerAdvice(new com.helix.quant.system.AuthorizationExceptionHandler()).build();
    }

    @Test
    void returnsAcceptedWhenResultIsNotReady() throws Exception {
        when(service.lookupForOwner("bt_1", "usr_1")).thenReturn(new BacktestResultService.ResultLookup(
                snapshot(BacktestRunStatus.PERSISTING), Optional.empty()));

        mockMvc.perform(get("/api/v1/backtests/bt_1/result").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isAccepted())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.status").value("persisting"));
    }

    @Test
    void returnsTerminalFailureWhenEventFinishedWithoutResultRow() throws Exception {
        when(service.lookupForOwner("bt_1", "usr_1")).thenReturn(new BacktestResultService.ResultLookup(
                snapshot(BacktestRunStatus.FAILED), Optional.empty()));

        mockMvc.perform(get("/api/v1/backtests/bt_1/result").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isAccepted())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.runId").value("bt_1"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.status").value("failed"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.errorCode")
                        .value("CLICKHOUSE_DATA_INVALID"));
    }

    @Test
    void returnsResultWhenStored() throws Exception {
        BacktestResult result = new BacktestResult("res_1", "bt_1", "1.0", "succeeded", null,
                java.util.Map.of(), java.util.Map.of(), java.util.Map.of(), java.util.Map.of(), "sha256:x");
        when(service.lookupForOwner("bt_1", "usr_1")).thenReturn(new BacktestResultService.ResultLookup(
                snapshot(BacktestRunStatus.SUCCEEDED), Optional.of(result)));

        mockMvc.perform(get("/api/v1/backtests/bt_1/result").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isOk())
                // 只断言 200 的话，返回空对象或错字段都能过——把关键字段钉住。
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.resultId").value("res_1"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.runId").value("bt_1"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.status").value("succeeded"));

        verify(service).lookupForOwner("bt_1", "usr_1");
    }

    @Test
    void rejectsResultReadWithoutPermission() throws Exception {
        doThrow(new com.helix.quant.entitlement.PermissionDeniedException("BACKTEST_READ"))
                .when(permissions).requirePermission("usr_1", "BACKTEST_READ");

        mockMvc.perform(get("/api/v1/backtests/bt_1/result").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isForbidden());
    }

    private static BacktestRunSnapshot snapshot(BacktestRunStatus status) {
        return new BacktestRunSnapshot("bt_1", "usr_1", "sv_1", status, status == BacktestRunStatus.PERSISTING ? 90 : 100,
                status.name().toLowerCase(), "idem", Map.of(), OffsetDateTime.now(ZoneOffset.UTC),
                null, null, 0, null, null, 0, "CLICKHOUSE_DATA_INVALID");
    }
}
