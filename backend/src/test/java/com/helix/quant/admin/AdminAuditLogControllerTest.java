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

class AdminAuditLogControllerTest {
    private MockMvc mockMvc;
    private AdminAuditLogService service;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(AdminAuditLogService.class);
        permissions = mock(PermissionChecker.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new AdminAuditLogController(service, permissions))
                .setControllerAdvice(new com.helix.quant.system.AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void returnsAuditEntriesForAuthorizedAdmin() throws Exception {
        when(service.get(null, null, "", "", null, null)).thenReturn(new AdminAuditLogPage(
                OffsetDateTime.parse("2026-08-14T07:00:00Z"),
                1,
                List.of(new AdminAuditLogPage.Item(
                        "audit_1", OffsetDateTime.parse("2026-08-14T06:59:00Z"), "usr_admin", "管理员",
                        "POINTS_ADJUST", "points_account", "acct_1", "补发样例积分", "SUCCESS", "trace_1",
                        "{}", "{\"amount\":10}"))));

        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .principal(new UsernamePasswordAuthenticationToken(new AuthPrincipal("usr_admin", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].action").value("POINTS_ADJUST"))
                .andExpect(jsonPath("$.items[0].beforeSummary").value("{}"));
    }

    @Test
    void passesFiltersAndLimitToService() throws Exception {
        when(service.get(25, null, "LOGIN", "session", null, null))
                .thenReturn(new AdminAuditLogPage(OffsetDateTime.parse("2026-08-14T07:00:00Z"), 0, List.of()));

        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .param("limit", "25")
                        .param("action", "LOGIN")
                        .param("resourceType", "session")
                        .principal(new UsernamePasswordAuthenticationToken(new AuthPrincipal("usr_admin", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void deniesAdminWithoutAuditPermission() throws Exception {
        doThrow(new PermissionDeniedException("ADMIN_AUDIT_READ"))
                .when(permissions).requirePermission("usr_user", "ADMIN_AUDIT_READ");

        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .principal(new UsernamePasswordAuthenticationToken(new AuthPrincipal("usr_user", "ses_1"), null, List.of())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
    }
}
