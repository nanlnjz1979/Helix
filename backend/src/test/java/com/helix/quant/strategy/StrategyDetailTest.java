package com.helix.quant.strategy;

import com.helix.quant.auth.AuthPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class StrategyDetailTest {
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        StrategyService service = mock(StrategyService.class);
        when(service.get(eq("usr_1"), eq("st_1"))).thenReturn(new StrategyDetail(
                "st_1", "均线策略", "趋势策略", "技术指标", "sv_2", 2,
                "print(2)", Map.of("window", 30), "sha256:def", "draft",
                OffsetDateTime.parse("2026-08-13T11:00:00Z"), List.of()));
        mockMvc = MockMvcBuilders.standaloneSetup(new StrategyController(service))
                .setControllerAdvice(new StrategyExceptionHandler()).build();
    }

    @Test
    void returnsCurrentVersionSourceAndParametersForOwner() throws Exception {
        mockMvc.perform(get("/api/v1/strategies/st_1")
                        .principal(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("st_1"))
                .andExpect(jsonPath("$.currentVersionId").value("sv_2"))
                .andExpect(jsonPath("$.versionNo").value(2))
                .andExpect(jsonPath("$.code").value("print(2)"))
                .andExpect(jsonPath("$.parameters.window").value(30))
                .andExpect(jsonPath("$.codeHash").value("sha256:def"));
    }
}
