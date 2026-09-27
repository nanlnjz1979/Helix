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

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminLifecycleOverviewControllerTest {
    private MockMvc mockMvc;
    private AdminLifecycleOverviewService service;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(AdminLifecycleOverviewService.class);
        permissions = mock(PermissionChecker.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new AdminLifecycleOverviewController(service, permissions))
                .setControllerAdvice(new AdminLifecycleOverviewExceptionHandler(), new com.helix.quant.system.AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void returnsLifecycleOverviewForAuthorizedAdmin() throws Exception {
        when(service.get()).thenReturn(sample());

        mockMvc.perform(get("/api/v1/admin/lifecycle/overview")
                        .principal(new UsernamePasswordAuthenticationToken(new AuthPrincipal("usr_admin", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policy.resultRetentionDays").value(90))
                .andExpect(jsonPath("$.latestCleanupRun.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.summary.orphanArtifacts").value(2))
                .andExpect(jsonPath("$.recentArtifacts[0].id").value("art_1"));
    }

    @Test
    void deniesAdminWithoutLifecycleReadPermission() throws Exception {
        doThrow(new PermissionDeniedException("ADMIN_LIFECYCLE_READ"))
                .when(permissions).requirePermission("usr_user", "ADMIN_LIFECYCLE_READ");

        mockMvc.perform(get("/api/v1/admin/lifecycle/overview")
                        .principal(new UsernamePasswordAuthenticationToken(new AuthPrincipal("usr_user", "ses_1"), null, List.of())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
    }

    @Test
    void keepsMissingCleanupAsNull() throws Exception {
        when(service.get()).thenReturn(new AdminLifecycleOverview(
                OffsetDateTime.parse("2026-08-14T07:00:00Z"),
                new AdminLifecycleOverview.Policy(90, 14, 30, 48), null,
                new AdminLifecycleOverview.Summary(0, 0, 0, 0, 0), List.of(), List.of(),
                new AdminLifecycleOverview.Owner("ops", null)));

        mockMvc.perform(get("/api/v1/admin/lifecycle/overview")
                        .principal(new UsernamePasswordAuthenticationToken(new AuthPrincipal("usr_admin", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.latestCleanupRun").value(org.hamcrest.Matchers.nullValue()));
    }

    private AdminLifecycleOverview sample() {
        OffsetDateTime now = OffsetDateTime.parse("2026-08-14T07:00:00Z");
        return new AdminLifecycleOverview(now, new AdminLifecycleOverview.Policy(90, 14, 30, 48),
                new AdminLifecycleOverview.CleanupRun("cleanup_1", now.minusHours(1), now.minusMinutes(55), "SUCCEEDED", 100, 20, 3, 2, null),
                new AdminLifecycleOverview.Summary(60, 20, 10, 2, 1024),
                List.of(new AdminLifecycleOverview.Artifact("art_1", "report", "ELIGIBLE", now.minusDays(31), now.minusDays(1), 100, "run_1", "retention expired")),
                List.of(new AdminLifecycleOverview.Alert("ORPHAN_ARTIFACT", "warning", "发现孤儿产物", "需要对账", "lifecycle", "检查临时对象")),
                new AdminLifecycleOverview.Owner("platform-ops", "ops@helix.local"));
    }
}
