package com.helix.quant.auth;

import com.helix.quant.system.AuthorizationExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MfaControllerTest {
    private MockMvc mockMvc;
    private MfaService service;

    @BeforeEach
    void setUp() {
        service = mock(MfaService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new MfaController(service))
                .setControllerAdvice(new AuthExceptionHandler(), new AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void startsSetupForAuthenticatedUser() throws Exception {
        when(service.setup("usr_1")).thenReturn(new MfaResponses.MfaSetupResponse("pending",
                "otpauth://totp/Helix", OffsetDateTime.parse("2026-08-15T12:10:00Z")));

        mockMvc.perform(post("/api/v1/me/mfa/setup").principal(authentication("usr_1")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("pending"));
    }

    @Test
    void rejectsSetupWithoutAuthentication() throws Exception {
        mockMvc.perform(post("/api/v1/me/mfa/setup"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_ERROR"));
        verifyNoInteractions(service);
    }

    @Test
    void mapsAlreadyEnabledAndInvalidCode() throws Exception {
        doThrow(new MfaAlreadyEnabledException()).when(service).setup("usr_1");
        mockMvc.perform(post("/api/v1/me/mfa/setup").principal(authentication("usr_1")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MFA_ALREADY_ENABLED"));

        doThrow(new MfaCodeInvalidException()).when(service).confirm("usr_1", "000000");
        mockMvc.perform(post("/api/v1/me/mfa/confirm").principal(authentication("usr_1"))
                        .contentType("application/json").content("{\"code\":\"000000\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("MFA_CODE_INVALID"));
    }

    @Test
    void disablesMfaWithNoContent() throws Exception {
        mockMvc.perform(delete("/api/v1/me/mfa").principal(authentication("usr_1"))
                        .contentType("application/json").content("{\"code\":\"123456\"}"))
                .andExpect(status().isNoContent());
        verify(service).disable("usr_1", "123456");
    }

    private static UsernamePasswordAuthenticationToken authentication(String userId) {
        return new UsernamePasswordAuthenticationToken(new AuthPrincipal(userId, "ses_1"), null, List.of());
    }
}
