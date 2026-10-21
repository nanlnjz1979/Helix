package com.helix.quant.auth;

import com.helix.quant.entitlement.DefaultEntitlementProvisioner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AuthServiceTest {
    private UserRepository users;
    private SessionRepository sessions;
    private AuthTokenPort tokens;
    private PasswordService passwords;
    private PasswordChangeService passwordChanges;
    private EmailVerificationService emailVerification;
    private DefaultEntitlementProvisioner defaultEntitlements;
    private AuthService service;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        sessions = mock(SessionRepository.class);
        tokens = mock(AuthTokenPort.class);
        passwords = mock(PasswordService.class);
        defaultEntitlements = mock(DefaultEntitlementProvisioner.class);
        passwordChanges = mock(PasswordChangeService.class);
        service = new AuthService(users, sessions, tokens, passwords, null, defaultEntitlements,
                passwordChanges,
                java.time.Clock.fixed(OffsetDateTime.parse("2026-08-13T00:00:00Z").toInstant(), ZoneOffset.UTC));
    }

    @Test
    void registersUserWithHashedPasswordAndSession() {
        when(users.findByEmail("alice@example.com")).thenReturn(Optional.empty());
        when(passwords.hash("secret-123")).thenReturn("bcrypt-hash");
        when(users.insert(any(UserRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(sessions.insert(any(SessionRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(tokens.issueAccessToken(any(UserRecord.class), any(SessionRecord.class))).thenReturn("access");
        when(tokens.issueRefreshToken(any(SessionRecord.class))).thenReturn("refresh");

        AuthSessionResponse response = service.register("alice@example.com", "secret-123");

        assertThat(response.accessToken()).isEqualTo("access");
        assertThat(response.refreshToken()).isEqualTo("refresh");
        verify(users).insert(argThat(user -> user.passwordHash().equals("bcrypt-hash")));
        verify(defaultEntitlements).provision(response.userId());
        verify(sessions).insert(any(SessionRecord.class));
    }

    @Test
    void loginRejectsInvalidPasswordWithoutIssuingSession() {
        UserRecord user = user();
        when(users.findByEmail("alice@example.com")).thenReturn(Optional.of(user));
        when(passwords.matches("wrong", "bcrypt-hash")).thenReturn(false);

        assertThatThrownBy(() -> service.login("alice@example.com", "wrong"))
                .isInstanceOf(AuthenticationFailureException.class);
        verify(sessions, never()).insert(any());
        verify(tokens, never()).issueAccessToken(any(), any());
    }

    @Test
    void loginRejectsCorrectPasswordUntilEmailIsVerified() {
        UserRecord user = new UserRecord("usr_unverified", "alice@example.com", "bcrypt-hash", "active",
                false, false, null, OffsetDateTime.parse("2026-08-13T00:00:00Z"));
        when(users.findByEmail(user.email())).thenReturn(Optional.of(user));
        when(passwords.matches("secret-123", "bcrypt-hash")).thenReturn(true);

        assertThatThrownBy(() -> service.login(user.email(), "secret-123"))
                .isInstanceOf(EmailNotVerifiedException.class);
        verify(sessions, never()).insert(any());
        verify(tokens, never()).issueAccessToken(any(), any());
    }

    @Test
    void registrationReturnsEmailVerificationRequiredWithoutCreatingSession() {
        emailVerification = mock(EmailVerificationService.class);
        service = new AuthService(users, sessions, tokens, passwords, null, defaultEntitlements,
                passwordChanges, emailVerification,
                java.time.Clock.fixed(OffsetDateTime.parse("2026-08-13T00:00:00Z").toInstant(), ZoneOffset.UTC));
        when(users.findByEmail("new@example.com")).thenReturn(Optional.empty());
        when(passwords.hash("secret-123")).thenReturn("bcrypt-hash");
        when(users.insert(any(UserRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AuthSessionResponse response = service.register("new@example.com", "secret-123");

        assertThat(response).isInstanceOf(EmailVerificationRequiredResponse.class);
        verify(emailVerification).issue(argThat(user -> !user.emailVerified()), eq("register"));
        verifyNoInteractions(sessions, tokens);
    }

    @Test
    void flaggedLoginReturnsPasswordChangeChallengeWithoutIssuingSession() {
        UserRecord user = new UserRecord("usr_admin", "admin@example.com", "bcrypt-hash", "active",
                true, null, OffsetDateTime.parse("2026-08-13T00:00:00Z"));
        PasswordChangeRequiredResponse challenge = new PasswordChangeRequiredResponse(
                "pch_1", OffsetDateTime.parse("2026-08-13T00:10:00Z"));
        when(users.findByEmail("admin@example.com")).thenReturn(Optional.of(user));
        when(passwords.matches("bootstrap-password", "bcrypt-hash")).thenReturn(true);
        when(passwordChanges.createChallenge("usr_admin")).thenReturn(challenge);

        AuthSessionResponse response = service.login("admin@example.com", "bootstrap-password");

        assertThat(response).isSameAs(challenge);
        verify(passwordChanges).createChallenge("usr_admin");
        verify(sessions, never()).insert(any());
    }

    @Test
    void refreshRotatesAndRevokesOldSessionToken() {
        UserRecord user = user();
        SessionRecord session = session();
        when(tokens.verifyRefreshToken("refresh-old")).thenReturn(session.id());
        when(sessions.findById(session.id())).thenReturn(Optional.of(session));
        when(sessions.findUser(session.userId())).thenReturn(Optional.of(user));
        when(tokens.hashRefreshToken("refresh-old")).thenReturn("hash-old");
        when(sessions.revoke(session.id(), "rotated")).thenReturn(true);
        when(tokens.issueRefreshToken(any(SessionRecord.class))).thenReturn("refresh-new");
        when(tokens.issueAccessToken(any(UserRecord.class), any(SessionRecord.class))).thenReturn("access-new");
        when(sessions.insert(any(SessionRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AuthSessionResponse response = service.refresh("refresh-old");

        assertThat(response.refreshToken()).isEqualTo("refresh-new");
        verify(sessions).revoke(session.id(), "rotated");
        verify(sessions).insert(any(SessionRecord.class));
    }

    @Test
    void refreshRejectsWhenAnotherRequestAlreadyRotatedTheSameToken() {
        // 同一个 refresh token 被并发提交两次：撤销是抢占式的，第二个拿不到撤销权就必须被拒，
        // 否则一个令牌能换出两个会话，旧的也无法回收。
        UserRecord user = user();
        SessionRecord session = session();
        when(tokens.verifyRefreshToken("refresh-old")).thenReturn(session.id());
        when(sessions.findById(session.id())).thenReturn(Optional.of(session));
        when(sessions.findUser(session.userId())).thenReturn(Optional.of(user));
        when(tokens.hashRefreshToken("refresh-old")).thenReturn("hash-old");
        when(sessions.revoke(session.id(), "rotated")).thenReturn(false);

        assertThatThrownBy(() -> service.refresh("refresh-old"))
                .isInstanceOf(AuthenticationFailureException.class);

        verify(sessions, never()).insert(any(SessionRecord.class));
    }

    private static UserRecord user() {
        return new UserRecord("usr_1", "alice@example.com", "bcrypt-hash", "active",
                OffsetDateTime.parse("2026-08-13T00:00:00Z"));
    }

    private static SessionRecord session() {
        return new SessionRecord("ses_1", "usr_1", "hash-old",
                OffsetDateTime.parse("2026-08-13T00:00:00Z").plusDays(30), null,
                OffsetDateTime.parse("2026-08-13T00:00:00Z"));
    }
}
