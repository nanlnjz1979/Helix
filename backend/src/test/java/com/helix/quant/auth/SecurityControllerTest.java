package com.helix.quant.auth;

import com.helix.quant.system.AuthorizationExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SecurityControllerTest {
    private MockMvc mockMvc;
    private SessionService sessions;
    private MfaService mfa;
    private DeviceService devices;

    @BeforeEach
    void setUp() {
        sessions = mock(SessionService.class);
        mfa = mock(MfaService.class);
        devices = mock(DeviceService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new SecurityController(sessions, mfa, devices))
                .setControllerAdvice(new AuthExceptionHandler(), new AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void returnsOwnerScopedSecurityOverviewWithoutSecrets() throws Exception {
        when(sessions.list("usr_1", "ses_current")).thenReturn(List.of(
                new SessionSummary("ses_current", true,
                        OffsetDateTime.parse("2026-08-15T00:00:00Z"),
                        OffsetDateTime.parse("2026-09-14T00:00:00Z"))));
        when(mfa.status("usr_1")).thenReturn(new MfaStatus(true,
                OffsetDateTime.parse("2026-08-15T00:00:00Z")));
        when(devices.list("usr_1")).thenReturn(List.of(new RegisteredDevice(
                "dev_1", "WEB", "install_1", "1.0", "granted",
                OffsetDateTime.parse("2026-08-15T00:00:00Z"),
                OffsetDateTime.parse("2026-08-15T00:00:00Z"))));

        mockMvc.perform(get("/api/v1/me/security").principal(authentication("usr_1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mfa.enabled").value(true))
                .andExpect(jsonPath("$.sessions[0].id").value("ses_current"))
                .andExpect(jsonPath("$.devices[0].deviceId").value("dev_1"))
                .andExpect(jsonPath("$.devices[0].pushToken").doesNotExist())
                .andExpect(jsonPath("$.sessions[0].refreshTokenHash").doesNotExist());
    }

    @Test
    void rejectsMissingAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/me/security"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_ERROR"));
        verifyNoInteractions(sessions, mfa, devices);
    }

    private static UsernamePasswordAuthenticationToken authentication(String userId) {
        return new UsernamePasswordAuthenticationToken(new AuthPrincipal(userId, "ses_current"), null, List.of());
    }
}
