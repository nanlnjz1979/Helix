package com.helix.quant.entitlement;

import com.helix.quant.auth.AuthPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import com.helix.quant.strategy.PageInfo;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PointsLedgerControllerTest {
    private MockMvc mockMvc;
    private PointsLedgerQueryService ledger;

    @BeforeEach
    void setUp() {
        ledger = mock(PointsLedgerQueryService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new PointsLedgerController(ledger))
                .setControllerAdvice(new EntitlementExceptionHandler())
                .build();
    }

    @Test
    void listsOnlyTheAuthenticatedUsersImmutableLedgerPage() throws Exception {
        when(ledger.list("usr_1", "cursor-1", 25)).thenReturn(new PointsLedgerPage(
                List.of(new PointsLedgerEntry("ple_1", "HOLD", "10",
                        "-10", "10",
                        OffsetDateTime.parse("2026-08-15T10:00:00Z"))),
                new PageInfo("cursor-2", true, 25, 2)));

        mockMvc.perform(get("/api/v1/points/ledger")
                        .queryParam("cursor", "cursor-1")
                        .queryParam("pageSize", "25")
                        .principal(new UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value("ple_1"))
                .andExpect(jsonPath("$.items[0].type").value("HOLD"))
                .andExpect(jsonPath("$.items[0].amount").value("10"))
                .andExpect(jsonPath("$.items[0].availableDelta").value("-10"))
                .andExpect(jsonPath("$.items[0].heldDelta").value("10"))
                .andExpect(jsonPath("$.page.nextCursor").value("cursor-2"));

        org.mockito.Mockito.verify(ledger).list(eq("usr_1"), eq("cursor-1"), eq(25));
    }

    @Test
    void rejectsUnauthenticatedLedgerReads() throws Exception {
        mockMvc.perform(get("/api/v1/points/ledger"))
                .andExpect(status().isUnauthorized());
    }
}
