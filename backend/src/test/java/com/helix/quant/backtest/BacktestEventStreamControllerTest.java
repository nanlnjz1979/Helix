package com.helix.quant.backtest;

import com.helix.quant.auth.AuthPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class BacktestEventStreamControllerTest {
    private MockMvc mockMvc;
    private BacktestEventQueryService query;
    private com.helix.quant.entitlement.PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        query = mock(BacktestEventQueryService.class);
        permissions = mock(com.helix.quant.entitlement.PermissionChecker.class);
        doNothing().when(permissions).requirePermission(anyString(), anyString());
        mockMvc = MockMvcBuilders.standaloneSetup(new BacktestEventStreamController(query, true, permissions))
                .setControllerAdvice(new com.helix.quant.system.AuthorizationExceptionHandler()).build();
    }

    @Test
    void replaysSnapshotAndEventsAfterLastEventId() throws Exception {
        var snapshot = new BacktestRunSnapshot("bt_1", "usr_1", "sv_1", BacktestRunStatus.RUNNING,
                42, "running", "idem", Map.of(), OffsetDateTime.parse("2026-08-13T10:00:00Z"));
        var event = new BacktestEvent("evt_3", "bt_1", 3, OffsetDateTime.parse("2026-08-13T10:01:00Z"),
                "progress", Map.of("progress", 42), "sha256:x");
        when(query.replay("bt_1", "usr_1", 2)).thenReturn(new BacktestEventReplay(snapshot, List.of(event)));

        mockMvc.perform(get("/api/v1/backtests/bt_1/events")
                        .header("X-Helix-User-Id", "usr_1")
                        .header("Last-Event-ID", "2"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("text/event-stream")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("event:snapshot")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("id:3")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("progress")));
    }

    @Test
    void rejectsEventReadWithoutPermission() throws Exception {
        doThrow(new com.helix.quant.entitlement.PermissionDeniedException("BACKTEST_READ"))
                .when(permissions).requirePermission("usr_1", "BACKTEST_READ");

        mockMvc.perform(get("/api/v1/backtests/bt_1/events").header("X-Helix-User-Id", "usr_1"))
                .andExpect(status().isForbidden());
    }
}
