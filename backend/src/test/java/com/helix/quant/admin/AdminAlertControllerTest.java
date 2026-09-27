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

class AdminAlertControllerTest {
    private MockMvc mockMvc;
    private AdminAlertService service;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(AdminAlertService.class);
        permissions = mock(PermissionChecker.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new AdminAlertController(service, permissions))
                .setControllerAdvice(new AdminOverviewExceptionHandler(), new com.helix.quant.system.AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void returnsAlertsForAuthorizedAdmin() throws Exception {
        when(service.get()).thenReturn(new AdminAlert(OffsetDateTime.parse("2026-08-14T07:00:00Z"),
                new AdminAlert.Summary(1, 0, 0),
                List.of(new AdminAlert.Item("OUTBOX_PUBLISH_FAILED", "critical", "Outbox 发布失败", "检查发布器", "outbox", "检查重试"))));

        mockMvc.perform(get("/api/v1/admin/alerts")
                        .principal(new UsernamePasswordAuthenticationToken(new AuthPrincipal("usr_admin", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.critical").value(1))
                .andExpect(jsonPath("$.alerts[0].code").value("OUTBOX_PUBLISH_FAILED"));
    }

    @Test
    void deniesAdminWithoutAlertPermission() throws Exception {
        doThrow(new PermissionDeniedException("ADMIN_ALERTS_READ"))
                .when(permissions).requirePermission("usr_user", "ADMIN_ALERTS_READ");

        mockMvc.perform(get("/api/v1/admin/alerts")
                        .principal(new UsernamePasswordAuthenticationToken(new AuthPrincipal("usr_user", "ses_1"), null, List.of())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
    }
}
