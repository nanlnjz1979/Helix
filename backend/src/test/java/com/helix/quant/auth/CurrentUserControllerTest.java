package com.helix.quant.auth;

import com.helix.quant.entitlement.EntitlementQueryService;
import com.helix.quant.entitlement.EntitlementSummary;
import com.helix.quant.entitlement.MemberCategorySummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CurrentUserControllerTest {
    private MockMvc mockMvc;
    private UserRepository users;
    private EntitlementQueryService entitlements;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        entitlements = mock(EntitlementQueryService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new CurrentUserController(users, entitlements)).build();
    }

    @Test
    void projectsAdminIdentityWithLowercasePublicRoleAndEffectivePermissions() throws Exception {
        when(users.findById("usr_admin")).thenReturn(java.util.Optional.of(user("usr_admin", "admin@example.com")));
        when(entitlements.getEntitlements("usr_admin")).thenReturn(summary("ADMIN", List.of("ADMIN_USER_READ", "ADMIN_OVERVIEW_READ")));

        mockMvc.perform(get("/api/v1/me").principal(authentication("usr_admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("usr_admin"))
                .andExpect(jsonPath("$.role").value("admin"))
                .andExpect(jsonPath("$.memberCategory").value("ADMIN"))
                .andExpect(jsonPath("$.permissions[0]").value("ADMIN_USER_READ"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void projectsOrdinaryIdentityWithUserRole() throws Exception {
        when(users.findById("usr_user")).thenReturn(java.util.Optional.of(user("usr_user", "user@example.com")));
        when(entitlements.getEntitlements("usr_user")).thenReturn(summary("STRATEGY_USER", List.of("STRATEGY_READ")));

        mockMvc.perform(get("/api/v1/me").principal(authentication("usr_user")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("user"))
                .andExpect(jsonPath("$.memberCategory").value("STRATEGY_USER"))
                .andExpect(jsonPath("$.permissions[0]").value("STRATEGY_READ"));
    }

    private static UserRecord user(String id, String email) {
        return new UserRecord(id, email, "hashed-value", "active", OffsetDateTime.parse("2026-08-16T00:00:00Z"));
    }

    private static EntitlementSummary summary(String category, List<String> permissions) {
        return new EntitlementSummary(new MemberCategorySummary(category, category), 1, permissions,
                Map.of(), Map.of(), List.of());
    }

    private static UsernamePasswordAuthenticationToken authentication(String userId) {
        return new UsernamePasswordAuthenticationToken(new AuthPrincipal(userId, "ses_current"), null, List.of());
    }
}
