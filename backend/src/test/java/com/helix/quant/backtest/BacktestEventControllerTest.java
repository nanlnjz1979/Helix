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

class BacktestEventControllerTest {
    private MockMvc mockMvc;
    private BacktestEventService service;
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final String signingSecret = "test-internal-secret";

    @BeforeEach
    void setUp() {
        service = mock(BacktestEventService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new BacktestEventController(service)).build();
    }

    @Test
    void acknowledgesAcceptedEvent() throws Exception {
        when(service.accept(any(), any())).thenReturn(new BacktestEventAcceptance("evt_1", false));

        String body = objectMapper.writeValueAsString(new BacktestEvent(
                "evt_1", "bt_1", 1,
                OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC),
                "queued", Map.of(), BacktestEventPayloadChecksum.sha256(objectMapper, Map.of())));
        mockMvc.perform(post("/internal/v1/backtests/bt_1/events")
                        .contentType("application/json")
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.eventId").value("evt_1"))
                .andExpect(jsonPath("$.duplicate").value(false));
    }

}
