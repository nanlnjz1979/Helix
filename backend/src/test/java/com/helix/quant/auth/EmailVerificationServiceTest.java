package com.helix.quant.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmailVerificationServiceTest {
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-08-16T12:00:00Z");
    private EmailVerificationRequestRepository requests;
    private UserRepository users;
    private EmailVerificationDelivery delivery;
    private JdbcOperations jdbc;
    private EmailVerificationService service;

    @BeforeEach
    void setUp() {
        requests = mock(EmailVerificationRequestRepository.class);
        users = mock(UserRepository.class);
        delivery = mock(EmailVerificationDelivery.class);
        jdbc = mock(JdbcOperations.class);
        service = new EmailVerificationService(requests, users, delivery, jdbc,
                Clock.fixed(Instant.parse("2026-08-16T12:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void verifiesTokenUpdatesUserAndConsumesRequest() {
        UserRecord user = new UserRecord("usr_1", "alice@example.com", "hash", "active",
                false, false, null, NOW.minusDays(1));
        String rawToken = "verification-token";
        EmailVerificationRequestRecord request = new EmailVerificationRequestRecord(
                "evr_1", user.id(), EmailVerificationService.sha256(rawToken), NOW.plusMinutes(15), null, "source", NOW);
        when(requests.findByTokenHash(EmailVerificationService.sha256(rawToken))).thenReturn(Optional.of(request));
        when(users.findById(user.id())).thenReturn(Optional.of(user));
        when(requests.consume("evr_1", NOW)).thenReturn(true);

        service.verify(rawToken);

        verify(users).markEmailVerified("usr_1", NOW);
        verify(requests).consume("evr_1", NOW);
    }

    @Test
    void rejectsExpiredTokenBeforeChangingUser() {
        UserRecord user = new UserRecord("usr_1", "alice@example.com", "hash", "active",
                false, false, null, NOW.minusDays(1));
        when(requests.findByTokenHash(anyString())).thenReturn(Optional.of(new EmailVerificationRequestRecord(
                "evr_1", user.id(), "hash", NOW.minusMinutes(1), null, "source", NOW.minusMinutes(20))));

        assertThatThrownBy(() -> service.verify("raw-token"))
                .isInstanceOf(AuthenticationFailureException.class);
        verifyNoInteractions(users, jdbc);
        verify(requests, never()).consume(anyString(), any());
    }
}
