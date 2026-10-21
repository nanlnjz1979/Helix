package com.helix.quant.auth;

import com.helix.quant.system.AuthorizationExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerMfaTest {
    private MockMvc mockMvc;
    private AuthService service;

    @BeforeEach
    void setUp() {
        service = mock(AuthService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new AuthController(service, new LoginAttemptLimiter(java.time.Clock.systemUTC())))
                .setControllerAdvice(new AuthExceptionHandler(), new AuthorizationExceptionHandler()).build();
    }

    @Test
    void mapsMfaLoginToAcceptedWithoutTokenFields() throws Exception {
        when(service.login("alice@example.com", "secret-123"))
                .thenReturn(new MfaChallengeResponse("mfc_1", OffsetDateTime.parse("2026-08-15T12:05:00Z")));

        mockMvc.perform(post("/api/v1/auth/login").contentType("application/json")
                        .content("{\"email\":\"alice@example.com\",\"password\":\"secret-123\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("mfa_required"))
                .andExpect(jsonPath("$.challengeId").value("mfc_1"))
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.refreshToken").doesNotExist());
    }

    @Test
    void mapsPasswordChangeLoginToAcceptedWithoutTokenFields() throws Exception {
        when(service.login("admin@example.com", "bootstrap-password"))
                .thenReturn(new PasswordChangeRequiredResponse(
                        "pch_1", OffsetDateTime.parse("2026-08-15T12:05:00Z")));

        mockMvc.perform(post("/api/v1/auth/login").contentType("application/json")
                        .content("{\"email\":\"admin@example.com\",\"password\":\"bootstrap-password\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("password_change_required"))
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.refreshToken").doesNotExist());
    }
}
