package com.helix.quant.simulator;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SimulatorCatchUpJobControllerTest {
    private MockMvc mockMvc;
    private SimulatorCatchUpJobService jobs;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        jobs = mock(SimulatorCatchUpJobService.class);
        permissions = mock(PermissionChecker.class);
        SimulatorSessionController controller = new SimulatorSessionController(
                mock(SimulatorSessionService.class), mock(SimulatorAdvanceService.class),
                mock(SimulatorQueryService.class), permissions, jobs);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new SimulatorExceptionHandler()).build();
    }

    @Test
    void createRequiresWritePermissionAndReturnsImmediatelyWithInitialProgress() throws Exception {
        when(jobs.create("owner-1", "sims_1", 5))
                .thenReturn(new SimulatorCatchUpJobCreateResponse("simcatch_1", "QUEUED", 5, 0));

        mockMvc.perform(post("/api/v1/simulator/sessions/sims_1/catch-up-jobs?maxDays=5")
                        .principal(authentication()))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.jobId").value("simcatch_1"))
                .andExpect(jsonPath("$.requestedDays").value(5))
                .andExpect(jsonPath("$.completedDays").value(0));

        verify(permissions).requirePermission("owner-1", "SIMULATOR_WRITE");
        verify(jobs).create("owner-1", "sims_1", 5);
    }

    @Test
    void getRequiresReadPermissionAndReturnsPersistedProgress() throws Exception {
        when(jobs.get("owner-1", "sims_1", "simcatch_1")).thenReturn(new SimulatorCatchUpJobResponse(
                "simcatch_1", "RUNNING", 5, 2, LocalDate.of(2026, 10, 12), "simadv_2", null,
                OffsetDateTime.of(2026, 10, 12, 9, 0, 0, 0, ZoneOffset.UTC)));

        mockMvc.perform(get("/api/v1/simulator/sessions/sims_1/catch-up-jobs/simcatch_1")
                        .principal(authentication()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.completedDays").value(2))
                .andExpect(jsonPath("$.currentAdvanceId").value("simadv_2"));

        verify(permissions).requirePermission("owner-1", "SIMULATOR_READ");
        verify(jobs).get("owner-1", "sims_1", "simcatch_1");
    }

    private UsernamePasswordAuthenticationToken authentication() {
        return new UsernamePasswordAuthenticationToken(new AuthPrincipal("owner-1", "auth_1"), null, List.of());
    }
}
