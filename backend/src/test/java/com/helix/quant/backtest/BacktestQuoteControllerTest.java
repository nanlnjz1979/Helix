package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BacktestQuoteControllerTest {
    private MockMvc mockMvc;
    private BacktestQuoteService service;

    @BeforeEach
    void setUp() {
        service = mock(BacktestQuoteService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new BacktestQuoteController(service, true, (user, permission) -> { })).build();
    }

    @Test
    void returnsServerSideQuoteForDevelopmentIdentity() throws Exception {
        when(service.quote(any(), any())).thenReturn(new BacktestQuote(
                new BigDecimal("10"), new BigDecimal("20"), new BigDecimal("2"), 3,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(5), Map.of(), Map.of()));

        mockMvc.perform(post("/api/v1/backtests/quote")
                        .header("X-Helix-User-Id", "usr_1")
                        .contentType("application/json")
                        .content(new ObjectMapper().writeValueAsString(Map.of(
                                "strategyVersionId", "sv_1", "initialCapital", 100,
                                "dateRange", Map.of("start", "2024-01-01", "end", "2024-01-03")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quotedPoints").value(10));

        verify(service).quote(any(), any());
    }
}
