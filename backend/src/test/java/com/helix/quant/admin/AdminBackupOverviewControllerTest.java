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

class AdminBackupOverviewControllerTest {
    private MockMvc mockMvc;
    private AdminBackupOverviewService service;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(AdminBackupOverviewService.class);
        permissions = mock(PermissionChecker.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new AdminBackupOverviewController(service, permissions))
                .setControllerAdvice(new AdminBackupOverviewExceptionHandler(), new com.helix.quant.system.AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void returnsReadOnlyOverviewForAuthorizedAdmin() throws Exception {
        when(service.get()).thenReturn(sample());

        mockMvc.perform(get("/api/v1/admin/backups/overview")
                        .principal(new UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_admin", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policy.rpoMinutes").value(60))
                .andExpect(jsonPath("$.latestBackup.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.storage.status").value("HEALTHY"))
                .andExpect(jsonPath("$.latestRecoveryDrill.status").value("PASSED"));
    }

    @Test
    void deniesAdminWithoutBackupReadPermission() throws Exception {
        doThrow(new PermissionDeniedException("ADMIN_BACKUP_READ"))
                .when(permissions).requirePermission("usr_user", "ADMIN_BACKUP_READ");

        mockMvc.perform(get("/api/v1/admin/backups/overview")
                        .principal(new UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_user", "ses_1"), null, List.of())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
    }

    @Test
    void keepsMissingOperationalRecordsAsNull() throws Exception {
        when(service.get()).thenReturn(new AdminBackupOverview(
                OffsetDateTime.parse("2026-08-14T07:00:00Z"),
                new AdminBackupOverview.Policy(60, 240, 30),
                null, List.of(), null, null, List.of(),
                new AdminBackupOverview.Owner("platform-ops", "platform-ops@helix.local")));

        mockMvc.perform(get("/api/v1/admin/backups/overview")
                        .principal(new UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_admin", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.latestBackup").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.storage").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.latestRecoveryDrill").value(org.hamcrest.Matchers.nullValue()));
    }

    private AdminBackupOverview sample() {
        OffsetDateTime completedAt = OffsetDateTime.parse("2026-08-14T06:30:00Z");
        return new AdminBackupOverview(
                OffsetDateTime.parse("2026-08-14T07:00:00Z"),
                new AdminBackupOverview.Policy(60, 240, 30),
                new AdminBackupOverview.Backup("backup_1", completedAt, "SUCCEEDED", 1_048_576L, "VERIFIED", "object-storage"),
                List.of(new AdminBackupOverview.Backup("backup_0", completedAt.minusHours(1), "SUCCEEDED", 900_000L, "VERIFIED", "object-storage")),
                new AdminBackupOverview.Storage("HEALTHY", completedAt.plusMinutes(15), 10_485_760L, 1_073_741_824L, null),
                new AdminBackupOverview.RecoveryDrill("drill_1", OffsetDateTime.parse("2026-07-01T04:00:00Z"), "PASSED", 130, null),
                List.of(new AdminBackupOverview.Alert("BACKUP_AGE", "warning", "备份接近 RPO", "备份接近 RPO 阈值", "backup", "检查备份流水线")),
                new AdminBackupOverview.Owner("platform-ops", "platform-ops@helix.local"));
    }
}
