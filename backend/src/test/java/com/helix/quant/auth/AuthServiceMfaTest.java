package com.helix.quant.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.OffsetDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AuthServiceMfaTest {
    private UserRepository users;
    private SessionRepository sessions;
    private AuthTokenPort tokens;
    private PasswordService passwords;
    private MfaService mfa;
    private AuthService service;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        sessions = mock(SessionRepository.class);
        tokens = mock(AuthTokenPort.class);
        passwords = mock(PasswordService.class);
        mfa = mock(MfaService.class);
        service = new AuthService(users, sessions, tokens, passwords, mfa,
                Clock.fixed(Instant.parse("2026-08-15T12:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void returnsChallengeWithoutIssuingSessionWhenPasswordIsCorrectAndMfaEnabled() {
        UserRecord user = user();
        when(users.findByEmail("alice@example.com")).thenReturn(Optional.of(user));
        when(passwords.matches("secret-123", "hash")).thenReturn(true);
        when(mfa.isEnabled("usr_1")).thenReturn(true);
        when(mfa.createChallenge("usr_1")).thenReturn(new MfaChallengeResponse("mfc_1",
                OffsetDateTime.parse("2026-08-15T12:05:00Z")));

        AuthSessionResponse response = service.login("alice@example.com", "secret-123");

        assertThat(response).isInstanceOf(MfaChallengeResponse.class);
        assertThat(((MfaChallengeResponse) response).challengeId()).isEqualTo("mfc_1");
        verify(sessions, never()).insert(any());
        verify(tokens, never()).issueAccessToken(any(), any());
        verify(tokens, never()).issueRefreshToken(any());
    }

    @Test
    void doesNotQueryMfaWhenPasswordIsWrong() {
        when(users.findByEmail("alice@example.com")).thenReturn(Optional.of(user()));
        when(passwords.matches("wrong-123", "hash")).thenReturn(false);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.login("alice@example.com", "wrong-123"))
                .isInstanceOf(AuthenticationFailureException.class);

        verifyNoInteractions(mfa);
        verify(sessions, never()).insert(any());
    }

    private static UserRecord user() {
        return new UserRecord("usr_1", "alice@example.com", "hash", "active",
                OffsetDateTime.parse("2026-08-01T00:00:00Z"));
    }
}
