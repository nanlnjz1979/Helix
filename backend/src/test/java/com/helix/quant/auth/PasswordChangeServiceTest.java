package com.helix.quant.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PasswordChangeServiceTest {
    private PasswordChangeChallengeRepository challenges;
    private UserRepository users;
    private SessionRepository sessions;
    private PasswordService passwords;
    private AuthTokenPort tokens;
    private PasswordChangeService service;

    @BeforeEach
    void setUp() {
        challenges = mock(PasswordChangeChallengeRepository.class);
        users = mock(UserRepository.class);
        sessions = mock(SessionRepository.class);
        passwords = mock(PasswordService.class);
        tokens = mock(AuthTokenPort.class);
        service = new PasswordChangeService(challenges, users, sessions, passwords, tokens, null,
                Clock.fixed(Instant.parse("2026-08-15T12:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void changesPasswordClearsFlagAndIssuesSession() {
        PasswordChangeChallengeRecord challenge = new PasswordChangeChallengeRecord(
                "pch_1", "usr_admin", OffsetDateTime.parse("2026-08-15T12:10:00Z"), null,
                OffsetDateTime.parse("2026-08-15T12:00:00Z"));
        UserRecord user = new UserRecord("usr_admin", "admin@example.com", "old-hash", "active",
                true, null, OffsetDateTime.parse("2026-08-15T11:00:00Z"));
        when(challenges.findById("pch_1")).thenReturn(Optional.of(challenge));
        when(challenges.consume("pch_1")).thenReturn(true);
        when(users.findById("usr_admin")).thenReturn(Optional.of(user));
        when(passwords.hash("N7!riverCobalt_2026")).thenReturn("new-hash");
        when(tokens.issueRefreshToken(any(SessionRecord.class))).thenReturn("refresh");
        when(tokens.hashRefreshToken("refresh")).thenReturn("refresh-hash");
        when(tokens.issueAccessToken(any(UserRecord.class), any(SessionRecord.class))).thenReturn("access");
        when(tokens.accessTtlSeconds()).thenReturn(900L);
        when(sessions.insert(any(SessionRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AuthSessionResponse response = service.change("pch_1", "N7!riverCobalt_2026");

        assertThat(response.accessToken()).isEqualTo("access");
        verify(users).updateCredentials(eq("usr_admin"), eq("admin@example.com"), eq("new-hash"),
                eq(false), any(OffsetDateTime.class));
        verify(challenges).consume("pch_1");
        verify(sessions).insert(any(SessionRecord.class));
    }

    @Test
    void rejectsExpiredOrConsumedChallenge() {
        when(challenges.findById("pch_1")).thenReturn(Optional.of(new PasswordChangeChallengeRecord(
                "pch_1", "usr_admin", OffsetDateTime.parse("2026-08-15T11:59:00Z"), null,
                OffsetDateTime.parse("2026-08-15T11:00:00Z"))));

        assertThatThrownBy(() -> service.change("pch_1", "N7!riverCobalt_2026"))
                .isInstanceOf(AuthenticationFailureException.class);

        verifyNoInteractions(users, passwords, sessions);
    }

    @Test
    void rejectsWeakPasswordContainingProjectInformation() {
        PasswordChangeChallengeRecord challenge = new PasswordChangeChallengeRecord(
                "pch_1", "usr_admin", OffsetDateTime.parse("2026-08-15T12:10:00Z"), null,
                OffsetDateTime.parse("2026-08-15T12:00:00Z"));
        UserRecord user = new UserRecord("usr_admin", "admin@example.com", "old-hash", "active",
                true, null, OffsetDateTime.parse("2026-08-15T11:00:00Z"));
        when(challenges.findById("pch_1")).thenReturn(Optional.of(challenge));
        when(users.findById("usr_admin")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.change("pch_1", "HelixAdminPassword2026"))
                .isInstanceOf(AuthenticationFailureException.class)
                .hasMessageContaining("常见密码");

        verifyNoInteractions(passwords, sessions);
        verify(challenges, never()).consume(anyString());
    }
}
