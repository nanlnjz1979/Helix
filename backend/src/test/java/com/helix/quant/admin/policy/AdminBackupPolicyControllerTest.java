package com.helix.quant.admin.policy;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import com.helix.quant.entitlement.PermissionDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminBackupPolicyControllerTest {
    private MockMvc mockMvc;
    private AdminPolicyService service;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(AdminPolicyService.class);
        permissions = mock(PermissionChecker.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new AdminBackupPolicyController(service, permissions))
                .setControllerAdvice(new AdminPolicyExceptionHandler(),
                        new com.helix.quant.system.AuthorizationExceptionHandler())
                .build();
    }

    private UsernamePasswordAuthenticationToken principal(String userId) {
        return new UsernamePasswordAuthenticationToken(new AuthPrincipal(userId, "ses_1"), null, List.of());
    }

    private Map<String, Object> currentPolicy() {
        Map<String, Object> current = new LinkedHashMap<>();
        current.put("rpoMinutes", 60);
        current.put("rtoMinutes", 240);
        current.put("retentionDays", 30);
        current.put("ownerTeam", "quant-ops");
        current.put("ownerContact", "ops@example.com");
        return current;
    }

    @Test
    void returnsCurrentValuesAndHistoryForAReadOnlyAdmin() throws Exception {
        when(service.get(AdminPolicyKind.BACKUP)).thenReturn(new AdminPolicySnapshot(currentPolicy(), List.of(
                new AdminPolicyVersion("apv_1", "backup", 1, currentPolicy(), null, "初始化",
                        OffsetDateTime.parse("2026-08-14T06:00:00Z")))));

        mockMvc.perform(get("/api/v1/admin/backups/policy").principal(principal("usr_viewer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current.rpoMinutes").value(60))
                .andExpect(jsonPath("$.history[0].versionNo").value(1));

        // 只读管理员走的是 requireAnyPermission(READ, MANAGE)，不该被强制要求编辑权限。
        verify(permissions).requireAnyPermission(eq("usr_viewer"), eq("ADMIN_BACKUP_READ"),
                eq("ADMIN_BACKUP_POLICY_MANAGE"));
    }

    @Test
    void deniesReadingWithoutEitherPermission() throws Exception {
        doThrow(new PermissionDeniedException("ADMIN_BACKUP_READ"))
                .when(permissions).requireAnyPermission(eq("usr_none"), any(String[].class));

        mockMvc.perform(get("/api/v1/admin/backups/policy").principal(principal("usr_none")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
    }

    @Test
    void savesValuesAndReturnsTheNewVersion() throws Exception {
        when(service.save(eq(AdminPolicyKind.BACKUP), any(), eq("usr_admin"), eq("调低 RPO")))
                .thenReturn(new AdminPolicyVersion("apv_2", "backup", 2, currentPolicy(), "usr_admin", "调低 RPO",
                        OffsetDateTime.parse("2026-08-14T08:00:00Z")));

        mockMvc.perform(post("/api/v1/admin/backups/policy/versions")
                        .principal(principal("usr_admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rpoMinutes\":30,\"rtoMinutes\":240,\"retentionDays\":30,"
                                + "\"ownerTeam\":\"quant-ops\",\"ownerContact\":\"ops@example.com\","
                                + "\"reason\":\"调低 RPO\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versionNo").value(2))
                .andExpect(jsonPath("$.createdBy").value("usr_admin"));

        verify(permissions).requirePermission("usr_admin", "ADMIN_BACKUP_POLICY_MANAGE");
    }

    @Test
    void mapsValidationFailuresToBadRequest() throws Exception {
        when(service.save(eq(AdminPolicyKind.BACKUP), any(), any(), any()))
                .thenThrow(new AdminPolicyValidationException("retentionDays 必须大于 0"));

        mockMvc.perform(post("/api/v1/admin/backups/policy/versions")
                        .principal(principal("usr_admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rpoMinutes\":60,\"rtoMinutes\":240,\"retentionDays\":0,\"ownerTeam\":\"ops\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("retentionDays")));
    }

    @Test
    void mapsAnUnknownVersionToNotFound() throws Exception {
        when(service.applyVersion(eq(AdminPolicyKind.BACKUP), eq("missing"), any(), any()))
                .thenThrow(new AdminPolicyNotFoundException("missing"));

        mockMvc.perform(post("/api/v1/admin/backups/policy/versions/missing/apply")
                        .principal(principal("usr_admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"回滚\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ADMIN_POLICY_VERSION_NOT_FOUND"));
    }

    @Test
    void deniesSavingWithoutTheManagePermission() throws Exception {
        doThrow(new PermissionDeniedException("ADMIN_BACKUP_POLICY_MANAGE"))
                .when(permissions).requirePermission("usr_viewer", "ADMIN_BACKUP_POLICY_MANAGE");

        mockMvc.perform(post("/api/v1/admin/backups/policy/versions")
                        .principal(principal("usr_viewer"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rpoMinutes\":60,\"rtoMinutes\":240,\"retentionDays\":30,\"ownerTeam\":\"ops\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
    }
}
