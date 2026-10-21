package com.helix.quant.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerTest {
    private MockMvc mockMvc;
    private UserRepository users;
    private SessionRepository sessions;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        sessions = mock(SessionRepository.class);
        AuthTokenService tokenService = new AuthTokenService("01234567890123456789012345678901",
                Clock.fixed(Instant.parse("2026-08-13T00:00:00Z"), ZoneOffset.UTC), 900);
        AuthService service = new AuthService(users, sessions, tokenService,
                new PasswordService() {
                    public String hash(String value) { return "hash-" + value; }
                    public boolean matches(String value, String hash) { return hash.equals("hash-" + value); }
                }, Clock.fixed(Instant.parse("2026-08-13T00:00:00Z"), ZoneOffset.UTC));
        mockMvc = MockMvcBuilders.standaloneSetup(new AuthController(service, new LoginAttemptLimiter(java.time.Clock.systemUTC())))
                .setControllerAdvice(new AuthExceptionHandler()).build();
    }

    @Test
    void registerReturnsTokens() throws Exception {
        when(users.findByEmail("alice@example.com")).thenReturn(Optional.empty());
        when(users.insert(any(UserRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(sessions.insert(any(SessionRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(post("/api/v1/auth/register").contentType("application/json")
                        .content("{\"email\":\"alice@example.com\",\"password\":\"secret-123\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.userId").isNotEmpty());
    }

    @Test
    void invalidLoginReturnsUnauthorizedWithoutRevealingAccountState() throws Exception {
        when(users.findByEmail("alice@example.com")).thenReturn(Optional.empty());

        mockMvc.perform(post("/api/v1/auth/login").contentType("application/json")
                        .content("{\"email\":\"alice@example.com\",\"password\":\"wrong-123\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_ERROR"));
    }

    @Test
    void loginIsRateLimitedAfterRepeatedFailures() throws Exception {
        // 连续失败到上限后，下一次请求在校验口令之前就被拒，返回 429 并给出 Retry-After。
        when(users.findByEmail("alice@example.com")).thenReturn(Optional.empty());
        for (int attempt = 0; attempt < 10; attempt++) {
            mockMvc.perform(post("/api/v1/auth/login").contentType("application/json")
                            .content("{\"email\":\"alice@example.com\",\"password\":\"wrong-123\"}"))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/v1/auth/login").contentType("application/json")
                        .content("{\"email\":\"alice@example.com\",\"password\":\"wrong-123\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "300"))
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"));
    }

    @Test
    void flaggedLoginReturnsAcceptedPasswordChangeChallenge() throws Exception {
        AuthService service = mock(AuthService.class);
        when(service.login("admin@example.com", "bootstrap-password"))
                .thenReturn(new PasswordChangeRequiredResponse(
                        "pch_1", java.time.OffsetDateTime.parse("2026-08-15T12:10:00Z")));
        mockMvc = MockMvcBuilders.standaloneSetup(new AuthController(service, new LoginAttemptLimiter(java.time.Clock.systemUTC())))
                .setControllerAdvice(new AuthExceptionHandler()).build();

        mockMvc.perform(post("/api/v1/auth/login").contentType("application/json")
                        .content("{\"email\":\"admin@example.com\",\"password\":\"bootstrap-password\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("password_change_required"))
                .andExpect(jsonPath("$.challengeId").value("pch_1"))
                .andExpect(jsonPath("$.accessToken").doesNotExist());
    }

    @Test
    void emailVerificationRequestReturnsAccepted() throws Exception {
        EmailVerificationService verification = mock(EmailVerificationService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new EmailVerificationController(verification))
                .setControllerAdvice(new AuthExceptionHandler()).build();

        mockMvc.perform(post("/api/v1/auth/email/verification-request")
                        .contentType("application/json")
                        .content("{\"email\":\"alice@example.com\"}"))
                .andExpect(status().isAccepted());
        verify(verification).request(eq("alice@example.com"), anyString());
    }
}
