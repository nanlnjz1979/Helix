package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BacktestResultControllerTest {
    private MockMvc mockMvc;
    private BacktestResultService service;
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @BeforeEach
    void setUp() {
        service = mock(BacktestResultService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new BacktestResultController(service)).build();
    }

    @Test
    void acknowledgesAcceptedResult() throws Exception {
        when(service.accept(any(), any())).thenReturn(new BacktestResultAcceptance("res_1", false));
        BacktestResult result = new BacktestResult("res_1", "bt_1", "1.0", "succeeded",
                OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC), Map.of(), Map.of(), Map.of(), Map.of(), "sha256:x");

        mockMvc.perform(post("/internal/v1/backtests/bt_1/result")
                        .contentType("application/json")
                        .content(mapper.writeValueAsString(result)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.resultId").value("res_1"))
                .andExpect(jsonPath("$.duplicate").value(false));
    }
}
