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

class AdminEntitlementQualityControllerTest {
    private MockMvc mockMvc;
    private AdminEntitlementQualityService service;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(AdminEntitlementQualityService.class);
        permissions = mock(PermissionChecker.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new AdminEntitlementQualityController(service, permissions))
                .setControllerAdvice(new AdminOverviewExceptionHandler(), new com.helix.quant.system.AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void returnsQualityForAuthorizedAdmin() throws Exception {
        when(service.get()).thenReturn(new AdminEntitlementQuality(
                OffsetDateTime.parse("2026-08-14T07:00:00Z"),
                new AdminEntitlementQuality.Categories(4, 1, 0, 1),
                new AdminEntitlementQuality.Assignments(20, 1, 0),
                new AdminEntitlementQuality.Overrides(3, 2), List.of()));

        mockMvc.perform(get("/api/v1/admin/entitlement-quality")
                        .principal(new UsernamePasswordAuthenticationToken(new AuthPrincipal("usr_admin", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories.active").value(4))
                .andExpect(jsonPath("$.overrides.expiringNext7Days").value(2));
    }

    @Test
    void deniesAdminWithoutEntitlementQualityPermission() throws Exception {
        doThrow(new PermissionDeniedException("ADMIN_ENTITLEMENT_QUALITY_READ"))
                .when(permissions).requirePermission("usr_user", "ADMIN_ENTITLEMENT_QUALITY_READ");

        mockMvc.perform(get("/api/v1/admin/entitlement-quality")
                        .principal(new UsernamePasswordAuthenticationToken(new AuthPrincipal("usr_user", "ses_1"), null, List.of())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
    }
}
