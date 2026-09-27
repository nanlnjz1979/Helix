package com.helix.quant.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PasswordResetServiceTest {
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-08-15T12:00:00Z");

    private PasswordResetRequestRepository requests;
    private UserRepository users;
    private SessionRepository sessions;
    private PasswordService passwords;
    private PasswordResetDelivery delivery;
    private JdbcOperations jdbc;
    private PasswordResetService service;

    @BeforeEach
    void setUp() {
        requests = mock(PasswordResetRequestRepository.class);
        users = mock(UserRepository.class);
        sessions = mock(SessionRepository.class);
        passwords = mock(PasswordService.class);
        delivery = mock(PasswordResetDelivery.class);
        jdbc = mock(JdbcOperations.class);
        service = new PasswordResetService(requests, users, sessions, passwords, delivery, jdbc,
                Clock.fixed(Instant.parse("2026-08-15T12:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void doesNotRevealWhetherEmailExists() {
        when(users.findByEmail("missing@example.com")).thenReturn(Optional.empty());

        service.requestReset("missing@example.com", "127.0.0.1");

        verify(users).findByEmail("missing@example.com");
        verifyNoInteractions(requests, delivery);
    }

    @Test
    void deliversActiveUserTokenButStoresOnlyHash() {
        UserRecord user = activeUser();
        when(users.findByEmail(user.email())).thenReturn(Optional.of(user));
        when(requests.findRecentActive(eq(user.id()), anyString(), eq(NOW), eq(NOW.minusMinutes(1))))
                .thenReturn(Optional.empty());
        when(requests.create(any(PasswordResetRequestRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.requestReset(" Alice@Example.com ", "127.0.0.1");

        var requestCaptor = org.mockito.ArgumentCaptor.forClass(PasswordResetRequestRecord.class);
        var tokenCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(requests).create(requestCaptor.capture());
        verify(delivery).deliver(eq(user.email()), tokenCaptor.capture(), eq(NOW.plusMinutes(15)));
        assertThat(requestCaptor.getValue().tokenHash()).doesNotContain(tokenCaptor.getValue());
        assertThat(requestCaptor.getValue().sourceHash()).doesNotContain("127.0.0.1");
        assertThat(requestCaptor.getValue().expiresAt()).isEqualTo(NOW.plusMinutes(15));
    }

    @Test
    void suppressesDuplicateActiveRequestForSameUserAndSource() {
        UserRecord user = activeUser();
        when(users.findByEmail(user.email())).thenReturn(Optional.of(user));
        when(requests.findRecentActive(eq(user.id()), anyString(), eq(NOW), eq(NOW.minusMinutes(1))))
                .thenReturn(Optional.of(new PasswordResetRequestRecord(
                        "prr_existing", user.id(), "hash", NOW.plusMinutes(10), null, "source", NOW)));

        service.requestReset(user.email(), "127.0.0.1");

        verify(requests, never()).create(any());
        verifyNoInteractions(delivery);
    }

    @Test
    void deliveryUnavailableDoesNotLeaveUsableRequest() {
        UserRecord user = activeUser();
        when(users.findByEmail(user.email())).thenReturn(Optional.of(user));
        when(requests.findRecentActive(anyString(), anyString(), eq(NOW), eq(NOW.minusMinutes(1))))
                .thenReturn(Optional.empty());
        when(requests.create(any(PasswordResetRequestRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new PasswordResetDeliveryUnavailableException()).when(delivery)
                .deliver(eq(user.email()), anyString(), eq(NOW.plusMinutes(15)));
        when(requests.consume(anyString(), eq(NOW))).thenReturn(true);

        service.requestReset(user.email(), "127.0.0.1");

        verify(requests).consume(anyString(), eq(NOW));
    }

    @Test
    void resetsPasswordRevokesSessionsAndAuditsWithoutRawToken() {
        UserRecord user = activeUser();
        String rawToken = "raw-token-value";
        PasswordResetRequestRecord request = new PasswordResetRequestRecord(
                "prr_1", user.id(), sha256(rawToken), NOW.plusMinutes(15), null, "source", NOW);
        when(requests.findByTokenHash(sha256(rawToken))).thenReturn(Optional.of(request));
        when(users.findById(user.id())).thenReturn(Optional.of(user));
        when(requests.consume("prr_1", NOW)).thenReturn(true);
        when(passwords.hash("N7!riverCobalt_2026")).thenReturn("new-hash");

        service.resetPassword(rawToken, "N7!riverCobalt_2026");

        verify(users).updateCredentials(user.id(), user.email(), "new-hash", false, NOW);
        verify(sessions).revokeAllForUser(user.id(), "password_reset");
        verify(jdbc).update(argThat((String sql) -> sql.contains("PASSWORD_RESET")),
                any(), eq(user.id()), eq(user.email()));
        verify(requests).consume("prr_1", NOW);
    }

    @Test
    void resetPasswordMarksPreviouslyUnverifiedEmailAsVerified() {
        UserRecord user = new UserRecord("usr_1", "alice@example.com", "old-hash", "active",
                false, false, null, NOW.minusDays(30));
        String rawToken = "raw-token-value";
        PasswordResetRequestRecord request = new PasswordResetRequestRecord(
                "prr_1", user.id(), sha256(rawToken), NOW.plusMinutes(15), null, "source", NOW);
        when(requests.findByTokenHash(sha256(rawToken))).thenReturn(Optional.of(request));
        when(users.findById(user.id())).thenReturn(Optional.of(user));
        when(requests.consume("prr_1", NOW)).thenReturn(true);
        when(passwords.hash("N7!riverCobalt_2026")).thenReturn("new-hash");

        service.resetPassword(rawToken, "N7!riverCobalt_2026");

        verify(users).markEmailVerified(user.id(), NOW);
    }

    @Test
    void rejectsExpiredOrReplayedTokenBeforeChangingCredentials() {
        UserRecord user = activeUser();
        when(requests.findByTokenHash(anyString())).thenReturn(Optional.of(new PasswordResetRequestRecord(
                "prr_1", user.id(), "hash", NOW.minusMinutes(1), null, "source", NOW.minusMinutes(20))));

        assertThatThrownBy(() -> service.resetPassword("raw-token-value", "N7!riverCobalt_2026"))
                .isInstanceOf(AuthenticationFailureException.class);

        verifyNoInteractions(users, passwords, sessions, jdbc);
        verify(requests, never()).consume(anyString(), any());
    }

    @Test
    void rejectsWeakPasswordWithoutConsumingToken() {
        UserRecord user = activeUser();
        when(requests.findByTokenHash(anyString())).thenReturn(Optional.of(new PasswordResetRequestRecord(
                "prr_1", user.id(), "hash", NOW.plusMinutes(15), null, "source", NOW)));
        when(users.findById(user.id())).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.resetPassword("raw-token-value", "short"))
                .isInstanceOf(PasswordResetValidationException.class);

        verify(requests, never()).consume(anyString(), any());
        verifyNoInteractions(passwords, sessions, jdbc);
    }

    private UserRecord activeUser() {
        return new UserRecord("usr_1", "alice@example.com", "old-hash", "active", false, NOW.minusDays(1), NOW.minusDays(30));
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(64);
            for (byte item : digest) result.append(String.format("%02x", item));
            return result.toString();
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
    }
}
