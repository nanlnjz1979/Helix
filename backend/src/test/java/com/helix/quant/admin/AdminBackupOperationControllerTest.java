package com.helix.quant.admin;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.backup.BackupNotConfiguredException;
import com.helix.quant.backup.BackupOperationInProgressException;
import com.helix.quant.backup.BackupOperationResult;
import com.helix.quant.backup.BackupOperationService;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminBackupOperationControllerTest {
    private MockMvc mockMvc;
    private BackupOperationService service;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(BackupOperationService.class);
        permissions = mock(PermissionChecker.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new AdminBackupOperationController(service, permissions))
                .setControllerAdvice(new AdminBackupOperationExceptionHandler(),
                        new com.helix.quant.system.AuthorizationExceptionHandler())
                .build();
    }

    private UsernamePasswordAuthenticationToken admin() {
        return new UsernamePasswordAuthenticationToken(new AuthPrincipal("usr_admin", "ses_1"), null, List.of());
    }

    @Test
    void runsABackupForAnAdminWithOperatePermission() throws Exception {
        when(service.runBackup()).thenReturn(new BackupOperationResult("BACKUP", "SUCCEEDED", "bk_1", "备份成功",
                OffsetDateTime.parse("2026-10-10T00:00:00Z")));

        mockMvc.perform(post("/api/v1/admin/backups/run").principal(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action").value("BACKUP"))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.backupId").value("bk_1"));

        verify(permissions).requirePermission("usr_admin", "ADMIN_BACKUP_OPERATE");
    }

    @Test
    void runsAStorageCheckForAnAdminWithOperatePermission() throws Exception {
        when(service.runStorageCheck()).thenReturn(new BackupOperationResult("STORAGE_CHECK", "SUCCEEDED", null,
                "存储巡检结果：HEALTHY", OffsetDateTime.parse("2026-10-10T00:00:00Z")));

        mockMvc.perform(post("/api/v1/admin/backups/storage-check").principal(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action").value("STORAGE_CHECK"))
                .andExpect(jsonPath("$.backupId").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void deniesAnAdminWithoutTheOperatePermission() throws Exception {
        doThrow(new PermissionDeniedException("ADMIN_BACKUP_OPERATE"))
                .when(permissions).requirePermission("usr_viewer", "ADMIN_BACKUP_OPERATE");

        mockMvc.perform(post("/api/v1/admin/backups/recovery-drill")
                        .principal(new UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_viewer", "ses_1"), null, List.of())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
    }

    @Test
    void mapsAConcurrentOperationToConflict() throws Exception {
        when(service.runRecoveryDrill()).thenThrow(new BackupOperationInProgressException("已有备份操作正在执行，请等待其完成后再试"));

        mockMvc.perform(post("/api/v1/admin/backups/recovery-drill").principal(admin()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BACKUP_OPERATION_IN_PROGRESS"));
    }

    @Test
    void mapsMissingConfigurationToAnActionableError() throws Exception {
        when(service.runBackup()).thenThrow(new BackupNotConfiguredException("helix.backup 配置不完整"));

        mockMvc.perform(post("/api/v1/admin/backups/run").principal(admin()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("BACKUP_NOT_CONFIGURED"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("HELIX_BACKUP_DIR")));
    }
}
