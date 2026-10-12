package com.helix.quant.admin;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminAlertServiceTest {
    @Test
    void derivesActionableAlertsWithoutExposingOperationalDetails() {
        AdminOverviewService overviewService = mock(AdminOverviewService.class);
        when(overviewService.get()).thenReturn(new AdminOverview(
                OffsetDateTime.parse("2026-08-14T07:00:00Z"),
                new AdminOverview.Runs(10, 2, Map.of(), 0, 0),
                new AdminOverview.Outbox(1, 2, null),
                new AdminOverview.Settlement(BigDecimal.ZERO, 1),
                new AdminOverview.Quality(1, 3),
                List.of(new AdminOverview.ServiceHealth("execution-gateway", "UNKNOWN", "Gateway 状态查询失败"))));

        AdminAlert result = new AdminAlertService(overviewService).get();

        assertEquals(2, result.summary().critical());
        assertEquals(2, result.summary().warning());
        assertEquals(1, result.summary().info());
        assertEquals(5, result.alerts().size());
        assertEquals("OUTBOX_PUBLISH_FAILED", result.alerts().get(0).code());
    }

    @Test
    void returnsEmptySummaryWhenOverviewIsHealthyAndHeartbeatIsKnown() {
        AdminOverviewService overviewService = mock(AdminOverviewService.class);
        when(overviewService.get()).thenReturn(new AdminOverview(
                OffsetDateTime.parse("2026-08-14T07:00:00Z"),
                new AdminOverview.Runs(0, 0, Map.of(), 0, 0),
                new AdminOverview.Outbox(0, 0, null),
                new AdminOverview.Settlement(BigDecimal.ZERO, 0),
                new AdminOverview.Quality(0, 0),
                List.of(new AdminOverview.ServiceHealth("helix-api", "UP", null))));

        AdminAlert result = new AdminAlertService(overviewService).get();

        assertEquals(new AdminAlert.Summary(0, 0, 0), result.summary());
        assertEquals(List.of(), result.alerts());
    }

    @Test
    void doesNotRaiseAPermanentAlertForServicesWithoutHeartbeat() {
        AdminOverviewService overviewService = mock(AdminOverviewService.class);
        when(overviewService.get()).thenReturn(new AdminOverview(
                OffsetDateTime.parse("2026-08-14T07:00:00Z"),
                new AdminOverview.Runs(0, 0, Map.of(), 0, 0),
                new AdminOverview.Outbox(0, 0, null),
                new AdminOverview.Settlement(BigDecimal.ZERO, 0),
                new AdminOverview.Quality(0, 0),
                List.of(AdminOverview.ServiceHealth.notInstrumented("qwe-worker", "心跳数据尚未接入"))));

        AdminAlert result = new AdminAlertService(overviewService).get();

        // 从未接入心跳的依赖会一直是 UNKNOWN；据此常驻一条提示会让整页脱敏，所以不告警
        assertEquals(new AdminAlert.Summary(0, 0, 0), result.summary());
        assertEquals(List.of(), result.alerts());
    }
}
