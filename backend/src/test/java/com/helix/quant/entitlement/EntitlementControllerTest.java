package com.helix.quant.entitlement;

import com.helix.quant.auth.AuthPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class EntitlementControllerTest {
    private MockMvc mockMvc;
    private EntitlementQueryService service;

    @BeforeEach
    void setUp() {
        service = mock(EntitlementQueryService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new EntitlementController(service))
                .setControllerAdvice(new EntitlementExceptionHandler())
                .build();
    }

    @Test
    void returnsCurrentCategoryPermissionsAndLimits() throws Exception {
        when(service.getEntitlements("usr_1")).thenReturn(new EntitlementSummary(
                "researcher_standard", "量化研究员标准版", 3,
                List.of("STRATEGY_READ", "STRATEGY_WRITE", "BACKTEST_CREATE"),
                Map.of("maxConcurrentRuns", 2, "maxDateRangeDays", 3650),
                Map.of("basePoints", 10), List.of()));

        mockMvc.perform(get("/api/v1/entitlements/me")
                        .principal(new UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.category.code").value("researcher_standard"))
                .andExpect(jsonPath("$.category.name").value("量化研究员标准版"))
                .andExpect(jsonPath("$.policyVersion").value(3))
                .andExpect(jsonPath("$.permissions[2]").value("BACKTEST_CREATE"))
                .andExpect(jsonPath("$.limits.maxConcurrentRuns").value(2));
    }

    @Test
    void returnsPointsAccountWithoutAllowingDirectMutation() throws Exception {
        when(service.getPointsAccount("usr_1")).thenReturn(new PointsAccountSummary(
                "pts_usr_1", "POINT", new BigDecimal("252"), new BigDecimal("6"), new BigDecimal("0")));

        mockMvc.perform(get("/api/v1/points/account")
                        .principal(new UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value("pts_usr_1"))
                .andExpect(jsonPath("$.currencyCode").value("POINT"))
                .andExpect(jsonPath("$.availableBalance").value(252))
                .andExpect(jsonPath("$.heldBalance").value(6));
    }

    @Test
    void rejectsUnauthenticatedEntitlementReads() throws Exception {
        mockMvc.perform(get("/api/v1/entitlements/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
    }
}
