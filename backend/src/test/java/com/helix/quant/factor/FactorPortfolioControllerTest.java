package com.helix.quant.factor;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FactorPortfolioControllerTest {
    private MockMvc mockMvc;
    private FactorResearchService service;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(FactorResearchService.class);
        permissions = mock(PermissionChecker.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new FactorResearchController(service, permissions))
                .setControllerAdvice(new FactorResearchExceptionHandler()).build();
    }

    @Test
    void createsPortfolioRunUsingTheExistingFactorResearchPermissionAndIdempotencyContract() throws Exception {
        when(service.createPortfolioRun(eq("owner-1"), eq("portfolio-key-1"), any()))
                .thenReturn(Map.of("runId", "fr_portfolio_1", "status", "queued"));

        mockMvc.perform(post("/api/v1/factor-research/portfolio-runs")
                        .principal(authentication())
                        .header("Idempotency-Key", "portfolio-key-1")
                        .contentType("application/json")
                        .content("""
                                {"factorVersionId":"factor-v1","datasetId":"daily","datasetVersion":"v1",
                                 "startDate":"2026-01-01","endDate":"2026-03-31","adjustmentMode":"none",
                                 "rebalanceFrequency":"monthly","holdingCount":30,"benchmark":"000300"}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.runId").value("fr_portfolio_1"));

        verify(permissions).requirePermission("owner-1", "FACTOR_RESEARCH_CREATE");
        verify(service).createPortfolioRun(eq("owner-1"), eq("portfolio-key-1"), any(FactorPortfolioRunRequest.class));
    }

    private UsernamePasswordAuthenticationToken authentication() {
        return new UsernamePasswordAuthenticationToken(new AuthPrincipal("owner-1", "session-1"), null, List.of());
    }
}
