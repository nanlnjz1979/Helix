package com.helix.quant.admin;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminOverviewServiceTest {
    @Test
    void addsExplicitUnknownStateForServicesWithoutHeartbeatData() {
        AdminOverviewRepository repository = mock(AdminOverviewRepository.class);
        OffsetDateTime now = OffsetDateTime.parse("2026-08-14T07:00:00Z");
        AdminOverviewRepository.Aggregates aggregates = new AdminOverviewRepository.Aggregates(
                42L, 3L, Map.of("queued", 3L, "succeeded", 30L), 2L, 1L,
                4L, 1L, now.minusMinutes(8), BigDecimal.valueOf(18.5d), 1L, 1L, 4L);
        when(repository.load(now)).thenReturn(aggregates);

        AdminOverview overview = new AdminOverviewService(repository).get(now);

        assertEquals("UNKNOWN", overview.services().get(1).status());
        assertEquals("心跳数据尚未接入", overview.services().get(1).reason());
        assertEquals(BigDecimal.valueOf(18.5d), overview.settlement().heldPoints());
    }

    @Test
    void mapsGatewayOperationalSummaryIntoTheExecutionGatewayService() {
        AdminOverviewRepository repository = mock(AdminOverviewRepository.class);
        GatewayOperationsClient gateway = mock(GatewayOperationsClient.class);
        OffsetDateTime now = OffsetDateTime.parse("2026-08-14T07:00:00Z");
        AdminOverviewRepository.Aggregates aggregates = new AdminOverviewRepository.Aggregates(
                42L, 3L, Map.of("queued", 3L, "succeeded", 30L), 2L, 1L,
                4L, 1L, now.minusMinutes(8), BigDecimal.valueOf(18.5d), 1L, 1L, 4L);
        when(repository.load(now)).thenReturn(aggregates);
        when(gateway.fetch()).thenReturn(GatewayOperationsSummary.up(2, 1, 4));

        AdminOverview overview = new AdminOverviewService(repository, gateway).get(now);

        AdminOverview.ServiceHealth service = overview.services().stream()
                .filter(item -> item.name().equals("execution-gateway"))
                .findFirst().orElseThrow();
        assertEquals("UP", service.status());
        assertEquals(2L, service.queuedTasks());
        assertEquals(1L, service.runningTasks());
        assertEquals(4L, service.failedTasksLast24h());
    }

    @Test
    void degradesOnlyGatewayWhenGatewayCannotBeReached() {
        AdminOverviewRepository repository = mock(AdminOverviewRepository.class);
        GatewayOperationsClient gateway = mock(GatewayOperationsClient.class);
        OffsetDateTime now = OffsetDateTime.parse("2026-08-14T07:00:00Z");
        AdminOverviewRepository.Aggregates aggregates = new AdminOverviewRepository.Aggregates(
                0L, 0L, Map.of(), 0L, 0L, 0L, 0L, null, BigDecimal.ZERO, 0L, 0L, 0L);
        when(repository.load(now)).thenReturn(aggregates);
        when(gateway.fetch()).thenReturn(GatewayOperationsSummary.down("Gateway 连接失败"));

        AdminOverview overview = new AdminOverviewService(repository, gateway).get(now);

        AdminOverview.ServiceHealth service = overview.services().stream()
                .filter(item -> item.name().equals("execution-gateway"))
                .findFirst().orElseThrow();
        assertEquals("DOWN", service.status());
        assertEquals("Gateway 连接失败", service.reason());
        assertEquals(null, service.queuedTasks());
    }

    @Test
    void reportsDisabledGatewayWithoutTaskMetrics() {
        AdminOverviewRepository repository = mock(AdminOverviewRepository.class);
        GatewayOperationsClient gateway = mock(GatewayOperationsClient.class);
        OffsetDateTime now = OffsetDateTime.parse("2026-08-14T07:00:00Z");
        AdminOverviewRepository.Aggregates aggregates = new AdminOverviewRepository.Aggregates(
                0L, 0L, Map.of(), 0L, 0L, 0L, 0L, null, BigDecimal.ZERO, 0L, 0L, 0L);
        when(repository.load(now)).thenReturn(aggregates);
        when(gateway.fetch()).thenReturn(GatewayOperationsSummary.disabled());

        AdminOverview.ServiceHealth service = new AdminOverviewService(repository, gateway).get(now).services().stream()
                .filter(item -> item.name().equals("execution-gateway"))
                .findFirst().orElseThrow();

        assertEquals("DISABLED", service.status());
        assertEquals("Gateway 已关闭", service.reason());
        assertEquals(null, service.queuedTasks());
        assertEquals(null, service.runningTasks());
        assertEquals(null, service.failedTasksLast24h());
    }
}
