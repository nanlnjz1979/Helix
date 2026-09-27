package com.helix.quant.auth;

import com.helix.quant.entitlement.PermissionDeniedException;
import com.helix.quant.system.AuthorizationExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.time.OffsetDateTime;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SessionControllerTest {
    private MockMvc mockMvc;
    private SessionService service;

    @BeforeEach
    void setUp() {
        service = mock(SessionService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new SessionController(service))
                .setControllerAdvice(new AuthExceptionHandler(), new AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void revokesAnAuthenticatedUsersSession() throws Exception {
        mockMvc.perform(delete("/api/v1/sessions/ses_1").principal(authentication("usr_1")))
                .andExpect(status().isNoContent());
        verify(service).revoke("usr_1", "ses_1");
    }

    @Test
    void revokesAllSessionsForAnAuthenticatedUser() throws Exception {
        mockMvc.perform(delete("/api/v1/sessions").principal(authentication("usr_1")))
                .andExpect(status().isNoContent());
        verify(service).revokeAll("usr_1");
    }

    @Test
    void listsAuthenticatedUsersSessions() throws Exception {
        when(service.list("usr_1", "ses_current")).thenReturn(List.of(
                new SessionSummary("ses_current", true,
                        OffsetDateTime.parse("2026-08-15T00:00:00Z"),
                        OffsetDateTime.parse("2026-09-14T00:00:00Z"))));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/v1/sessions").principal(authentication("usr_1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("ses_current"))
                .andExpect(jsonPath("$[0].current").value(true));
        verify(service).list("usr_1", "ses_current");
    }

    @Test
    void rejectsMissingAuthentication() throws Exception {
        mockMvc.perform(delete("/api/v1/sessions/ses_1"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_ERROR"));
        verifyNoInteractions(service);
    }

    @Test
    void mapsCrossUserSessionToForbidden() throws Exception {
        doThrow(new PermissionDeniedException("SESSION_REVOKE"))
                .when(service).revoke("usr_1", "ses_2");

        mockMvc.perform(delete("/api/v1/sessions/ses_2").principal(authentication("usr_1")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
    }

    @Test
    void rejectsMissingAuthenticationForFullRevoke() throws Exception {
        mockMvc.perform(delete("/api/v1/sessions"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_ERROR"));
        verifyNoInteractions(service);
    }

    private static UsernamePasswordAuthenticationToken authentication(String userId) {
        return new UsernamePasswordAuthenticationToken(new AuthPrincipal(userId, "ses_current"), null, List.of());
    }
}
