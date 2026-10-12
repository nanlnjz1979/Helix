package com.helix.quant.admin;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import com.helix.quant.entitlement.PermissionDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminOverviewControllerTest {
    private MockMvc mockMvc;
    private AdminOverviewService service;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(AdminOverviewService.class);
        permissions = mock(PermissionChecker.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new AdminOverviewController(service, permissions))
                .setControllerAdvice(new AdminOverviewExceptionHandler(), new com.helix.quant.system.AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void returnsOverviewForAuthorizedAdmin() throws Exception {
        when(service.get()).thenReturn(sample());

        mockMvc.perform(get("/api/v1/admin/overview")
                        .principal(new UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_admin", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runs.total").value(42))
                .andExpect(jsonPath("$.services[1].status").value("UP"))
                .andExpect(jsonPath("$.services[1].queuedTasks").value(2))
                .andExpect(jsonPath("$.services[1].runningTasks").value(1))
                .andExpect(jsonPath("$.services[1].failedTasksLast24h").value(4));
    }

    @Test
    void deniesAdminWithoutOverviewPermission() throws Exception {
        doThrow(new PermissionDeniedException("ADMIN_OVERVIEW_READ"))
                .when(permissions).requirePermission("usr_user", "ADMIN_OVERVIEW_READ");

        mockMvc.perform(get("/api/v1/admin/overview")
                        .principal(new UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_user", "ses_1"), null, List.of())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
    }

    private AdminOverview sample() {
        return new AdminOverview(
                OffsetDateTime.parse("2026-08-14T07:00:00Z"),
                new AdminOverview.Runs(42, 3, Map.of("queued", 3L), 2, 1),
                new AdminOverview.Outbox(4, 1, OffsetDateTime.parse("2026-08-14T06:52:00Z")),
                new AdminOverview.Settlement(java.math.BigDecimal.valueOf(18.5), 1),
                new AdminOverview.Quality(1, 4),
                List.of(new AdminOverview.ServiceHealth("helix-api", "UP", null),
                        new AdminOverview.ServiceHealth("execution-gateway", "UP", null, true, 2L, 1L, 4L)));
    }
}
