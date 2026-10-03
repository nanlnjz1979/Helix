package com.helix.quant.simulator;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InternalSimulatorControllerTest {
    private MockMvc mockMvc;
    private SimulatorAdvanceService service;
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @BeforeEach
    void setUp() {
        service = mock(SimulatorAdvanceService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new InternalSimulatorController(service))
                .setControllerAdvice(new SimulatorExceptionHandler())
                .build();
    }

    @Test
    void acknowledgesAcceptedResult() throws Exception {
        when(service.accept(eq("simadv_1"), any())).thenReturn(new SimulatorAdvanceAcceptance("simadv_1", false));
        Map<String, Object> body = Map.of(
                "schemaVersion", "1.0",
                "advanceId", "simadv_1",
                "sessionId", "sims_1",
                "tradeDate", "2026-10-09",
                "status", "succeeded",
                "expectedPortfolioStateVersion", 0,
                "dayTrades", List.of(),
                "portfolioState", Map.of("schemaVersion", "1.0", "cash", "100000", "positions", Map.of(),
                        "nextOrderId", 1, "strategyContext", Map.of(), "meta", Map.of("capitalBase", "100000")));

        mockMvc.perform(post("/internal/v1/simulator/advances/simadv_1/result")
                        .contentType("application/json")
                        .content(mapper.writeValueAsString(body)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.advanceId").value("simadv_1"))
                .andExpect(jsonPath("$.duplicate").value(false));
    }

    @Test
    void mapsStateConflictTo409() throws Exception {
        when(service.accept(eq("simadv_1"), any())).thenThrow(new SimulatorStateConflictException("simadv_1"));
        Map<String, Object> body = Map.of(
                "schemaVersion", "1.0",
                "advanceId", "simadv_1",
                "sessionId", "sims_1",
                "tradeDate", LocalDate.of(2026, 10, 9).toString(),
                "status", "succeeded",
                "expectedPortfolioStateVersion", 1,
                "portfolioState", Map.of("schemaVersion", "1.0", "cash", "1", "positions", Map.of(),
                        "nextOrderId", 1, "strategyContext", Map.of(), "meta", Map.of()));

        mockMvc.perform(post("/internal/v1/simulator/advances/simadv_1/result")
                        .contentType("application/json")
                        .content(mapper.writeValueAsString(body)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
    }
}
