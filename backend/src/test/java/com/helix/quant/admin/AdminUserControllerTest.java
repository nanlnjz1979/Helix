package com.helix.quant.admin;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import com.helix.quant.entitlement.PermissionDeniedException;
import com.helix.quant.system.AuthorizationExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminUserControllerTest {
    private MockMvc mockMvc;
    private AdminUserService service;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(AdminUserService.class);
        permissions = mock(PermissionChecker.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new AdminUserController(service, permissions))
                .setControllerAdvice(new AdminUserExceptionHandler(), new AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void listsUsersWithReadPermissionAndCursorFilters() throws Exception {
        when(service.list(any(AdminUserQuery.class))).thenReturn(new AdminUserPage(List.of(summary()),
                new com.helix.quant.strategy.PageInfo("next", true, 25, 1)));

        mockMvc.perform(get("/api/v1/admin/users")
                        .param("q", "alice")
                        .param("status", "active")
                        .param("role", "ADMIN")
                        .param("mfa", "enabled")
                        .param("cursor", "cursor-1")
                        .param("pageSize", "25")
                        .principal(authentication("usr_admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].email").value("alice@example.com"))
                .andExpect(jsonPath("$.items[0].roleName").value("管理员"))
                .andExpect(jsonPath("$.items[0].pointsAvailable").value(120))
                .andExpect(jsonPath("$.items[0].pointsHeld").value(5))
                .andExpect(jsonPath("$.page.nextCursor").value("next"));

        verify(permissions).requirePermission("usr_admin", "ADMIN_USER_READ");
        verify(service).list(new AdminUserQuery("alice", "active", "ADMIN", "enabled", "cursor-1", 25));
    }

    @Test
    void ordinaryUserReceivesForbiddenForUserList() throws Exception {
        doThrow(new PermissionDeniedException("ADMIN_USER_READ"))
                .when(permissions).requirePermission("usr_user", "ADMIN_USER_READ");

        mockMvc.perform(get("/api/v1/admin/users").principal(authentication("usr_user")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
    }

    @Test
    void returnsAcceptedForAdminPasswordResetWithoutSecret() throws Exception {
        when(service.requestPasswordReset("usr_admin", "usr_2", "support request"))
                .thenReturn(new AdminActionAccepted(true));

        mockMvc.perform(post("/api/v1/admin/users/usr_2/password-reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"support request\"}")
                        .principal(authentication("usr_admin")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.accepted").value(true))
                .andExpect(jsonPath("$.token").doesNotExist());

        verify(permissions).requirePermission("usr_admin", "ADMIN_PASSWORD_RESET");
    }

    @Test
    void returnsRevokedCountForSessionRevocation() throws Exception {
        when(service.revokeSessions("usr_admin", "usr_2", "security incident"))
                .thenReturn(new AdminUserSessionRevokeResponse(2));

        mockMvc.perform(post("/api/v1/admin/users/usr_2/sessions/revoke")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"security incident\"}")
                        .principal(authentication("usr_admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revokedCount").value(2));

        verify(permissions).requirePermission("usr_admin", "ADMIN_SESSION_REVOKE");
    }

    @Test
    void returnsAcceptedForAdminMfaResetWithoutSensitiveFields() throws Exception {
        when(service.resetMfa("usr_admin", "usr_2", "lost authenticator"))
                .thenReturn(new AdminActionAccepted(true));

        mockMvc.perform(post("/api/v1/admin/users/usr_2/mfa-reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"lost authenticator\"}")
                        .principal(authentication("usr_admin")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.accepted").value(true))
                .andExpect(jsonPath("$.secret").doesNotExist())
                .andExpect(jsonPath("$.recoveryCodes").doesNotExist());

        verify(permissions).requirePermission("usr_admin", "ADMIN_MFA_RESET");
    }

    private static UsernamePasswordAuthenticationToken authentication(String userId) {
        return new UsernamePasswordAuthenticationToken(new AuthPrincipal(userId, "ses_1"), null, List.of());
    }

    private static AdminUserSummary summary() {
        OffsetDateTime created = OffsetDateTime.parse("2026-08-15T00:00:00Z");
        return new AdminUserSummary("usr_2", "alice@example.com", "active", "ADMIN", "管理员", true,
                1, 3, created, created, new BigDecimal("120"), new BigDecimal("5"));
    }
}
