package com.helix.quant.backtest;

import com.helix.quant.auth.AuthPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DatasetCatalogControllerTest {
    private MockMvc mockMvc;
    private DatasetCatalogService service;

    @BeforeEach
    void setUp() {
        service = mock(DatasetCatalogService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new DatasetCatalogController(service))
                .setControllerAdvice(new DatasetCatalogExceptionHandler())
                .build();
    }

    @Test
    void listsReadyDatasetVersionsForAuthenticatedUser() throws Exception {
        when(service.listReady("usr_1")).thenReturn(new DatasetVersionPage(List.of(
                new DatasetVersionSummary("cn-stock-daily", "2026-08-11", "sha256:abc", "后复权",
                        List.of("none", "qfq", "hfq"),
                        LocalDate.parse("2020-01-01"), LocalDate.parse("2026-08-11"), "ready",
                        "v2", null, null, null, null, "versioned_view", "A 股个股日线", "CN_A_SHARE"))));

        mockMvc.perform(get("/api/v1/datasets")
                        .principal(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value("cn-stock-daily"))
                .andExpect(jsonPath("$.items[0].version").value("2026-08-11"))
                .andExpect(jsonPath("$.items[0].market").value("CN_A_SHARE"))
                .andExpect(jsonPath("$.items[0].qualityStatus").value("ready"));
        verify(service).listReady("usr_1");
    }

    @Test
    void rejectsMissingAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/datasets"))
                .andExpect(status().isUnauthorized());
    }
}
