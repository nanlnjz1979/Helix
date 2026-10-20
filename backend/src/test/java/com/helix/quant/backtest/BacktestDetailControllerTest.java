package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class BacktestDetailControllerTest {
    private MockMvc mockMvc;
    private BacktestTradeQueryService trades;
    private BacktestPositionQueryService positions;
    private com.helix.quant.entitlement.PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        trades = mock(BacktestTradeQueryService.class);
        positions = mock(BacktestPositionQueryService.class);
        permissions = mock(com.helix.quant.entitlement.PermissionChecker.class);
        doNothing().when(permissions).requirePermission(anyString(), anyString());
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new BacktestDetailController(trades, positions, true, permissions))
                .setControllerAdvice(new BacktestExceptionHandler(),
                        new com.helix.quant.system.AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void listsTradesWithCursorAndFilters() throws Exception {
        when(trades.list("bt_1", "user-1", "cursor-1", 25, "000001.SZ", "buy", null))
                .thenReturn(new BacktestTradePage(List.of(), "cursor-2", true));

        mockMvc.perform(get("/api/v1/backtests/bt_1/trades")
                        .header("X-Helix-User-Id", "user-1")
                        .param("cursor", "cursor-1")
                        .param("pageSize", "25")
                        .param("symbol", "000001.SZ")
                        .param("side", "buy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nextCursor").value("cursor-2"))
                .andExpect(jsonPath("$.hasNext").value(true));
    }

    @Test
    void listsTradesForOneExecutionDate() throws Exception {
        when(trades.list("bt_1", "user-1", null, null, null, null, LocalDate.of(2024, 1, 3)))
                .thenReturn(new BacktestTradePage(List.of(), null, false));

        mockMvc.perform(get("/api/v1/backtests/bt_1/trades")
                        .header("X-Helix-User-Id", "user-1")
                        .param("date", "2024-01-03"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasNext").value(false));

        verify(trades).list("bt_1", "user-1", null, null, null, null, LocalDate.of(2024, 1, 3));
    }

    @Test
    void getsPositionsByDate() throws Exception {
        when(positions.get("bt_1", "user-1", LocalDate.of(2024, 1, 2)))
                .thenReturn(new BacktestPositionSnapshot(LocalDate.of(2024, 1, 2), List.of(), null));

        mockMvc.perform(get("/api/v1/backtests/bt_1/positions")
                        .header("X-Helix-User-Id", "user-1")
                        .param("date", "2024-01-02"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value("2024-01-02"))
                .andExpect(jsonPath("$.items").isArray());
    }

    @Test
    void getsOneSymbolsDailyPositionSeries() throws Exception {
        when(positions.getSymbolSeries("bt_1", "user-1", "600519")).thenReturn(new BacktestSymbolPositionSeries(
                "600519", LocalDate.of(2024, 1, 2), LocalDate.of(2024, 1, 3),
                List.of(new BacktestSymbolPosition(LocalDate.of(2024, 1, 2), new java.math.BigDecimal("100"),
                        new java.math.BigDecimal("100000")))));

        mockMvc.perform(get("/api/v1/backtests/bt_1/positions/600519/series")
                        .header("X-Helix-User-Id", "user-1"))
                .andExpect(status().isOk())
                // 日期统一按 yyyy-MM-dd 输出，前端要拿它直接当净值图的 x 轴键
                .andExpect(jsonPath("$.symbol").value("600519"))
                .andExpect(jsonPath("$.from").value("2024-01-02"))
                .andExpect(jsonPath("$.items[0].marketValue").value(100000));
    }

    @Test
    void rejectsAnOverlongSymbolOnTheSeriesEndpoint() throws Exception {
        String symbol = "6".repeat(65);
        when(positions.getSymbolSeries("bt_1", "user-1", symbol))
                .thenThrow(new BacktestValidationException("symbol 过长"));

        mockMvc.perform(get("/api/v1/backtests/bt_1/positions/" + symbol + "/series")
                        .header("X-Helix-User-Id", "user-1"))
                .andExpect(status().isBadRequest());
    }
}
