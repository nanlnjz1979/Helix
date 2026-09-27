package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PointsInsufficientExceptionHandlerTest {
    @Test
    void mapsInsufficientPointsToUnprocessableEntity() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new FailingController())
                .setControllerAdvice(new EntitlementExceptionHandler()).build();

        mockMvc.perform(get("/fail"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("POINTS_INSUFFICIENT"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("需要 10")));
    }

    @RestController
    static class FailingController {
        @GetMapping("/fail")
        String fail() { throw new PointsInsufficientException(new BigDecimal("10"), new BigDecimal("2")); }
    }
}
