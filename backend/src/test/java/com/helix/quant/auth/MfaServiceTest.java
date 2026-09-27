package com.helix.quant.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class MfaServiceTest {
    private static final Instant NOW = Instant.parse("2026-08-15T12:00:00Z");
    private MfaRepository repository;
    private UserRepository users;
    private TotpProvider totp;
    private MfaSecretCipher cipher;
    private PasswordService passwords;
    private SessionRepository sessions;
    private MfaService service;

    @BeforeEach
    void setUp() {
        repository = mock(MfaRepository.class);
        users = mock(UserRepository.class);
        totp = mock(TotpProvider.class);
        cipher = mock(MfaSecretCipher.class);
        passwords = mock(PasswordService.class);
        sessions = mock(SessionRepository.class);
        service = new MfaService(repository, users, totp, cipher, passwords, sessions,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void createsPendingSetupWithEncryptedSecretAndProvisioningUri() {
        when(users.findById("usr_1")).thenReturn(Optional.of(user()));
        when(repository.findByUserId("usr_1")).thenReturn(Optional.empty());
        when(totp.generateSecret()).thenReturn("SECRET");
        when(totp.buildUri("Helix", "alice@example.com", "SECRET")).thenReturn("otpauth://totp/Helix");
        when(cipher.encrypt("SECRET")).thenReturn("v1:encrypted");
        when(repository.replacePendingSetup(eq("usr_1"), eq("v1:encrypted"), any(OffsetDateTime.class)))
                .thenReturn(pending());

        MfaResponses.MfaSetupResponse response = service.setup("usr_1");

        assertThat(response.status()).isEqualTo("pending");
        assertThat(response.otpauthUri()).isEqualTo("otpauth://totp/Helix");
        verify(repository).replacePendingSetup(eq("usr_1"), eq("v1:encrypted"), any(OffsetDateTime.class));
    }

    @Test
    void rejectsSetupWhenMfaIsAlreadyEnabled() {
        when(repository.findByUserId("usr_1")).thenReturn(Optional.of(enabled()));

        assertThatThrownBy(() -> service.setup("usr_1"))
                .isInstanceOf(MfaAlreadyEnabledException.class);
        verifyNoInteractions(totp, cipher);
    }

    @Test
    void confirmsCodeAndReturnsRecoveryCodesOnlyOnce() {
        when(repository.findByUserId("usr_1")).thenReturn(Optional.of(pending()));
        when(cipher.decrypt("v1:encrypted")).thenReturn("SECRET");
        when(totp.matches("SECRET", "123456", NOW)).thenReturn(true);
        when(passwords.hash(anyString())).thenReturn("recovery-hash");

        MfaResponses.MfaEnabledResponse response = service.confirm("usr_1", "123456");

        assertThat(response.status()).isEqualTo("enabled");
        assertThat(response.recoveryCodes()).hasSize(10);
        verify(repository).enable(eq("usr_1"), any(OffsetDateTime.class), anyList());
    }

    @Test
    void rejectsInvalidConfirmationWithoutEnablingMfa() {
        when(repository.findByUserId("usr_1")).thenReturn(Optional.of(pending()));
        when(cipher.decrypt("v1:encrypted")).thenReturn("SECRET");
        when(totp.matches("SECRET", "000000", NOW)).thenReturn(false);

        assertThatThrownBy(() -> service.confirm("usr_1", "000000"))
                .isInstanceOf(MfaCodeInvalidException.class);
        verify(repository, never()).enable(anyString(), any(), anyList());
    }

    @Test
    void disablesMfaAndRevokesAllRefreshSessions() {
        when(repository.findByUserId("usr_1")).thenReturn(Optional.of(enabled()));
        when(cipher.decrypt("v1:encrypted")).thenReturn("SECRET");
        when(totp.matches("SECRET", "123456", NOW)).thenReturn(true);

        service.disable("usr_1", "123456");

        verify(repository).disable("usr_1");
        verify(sessions).revokeAllForUser("usr_1", "mfa_disabled");
    }

    private static UserRecord user() {
        return new UserRecord("usr_1", "alice@example.com", "hash", "active",
                OffsetDateTime.parse("2026-08-01T00:00:00Z"));
    }

    private static MfaRecord pending() {
        return new MfaRecord("usr_1", "pending", "v1:encrypted", OffsetDateTime.ofInstant(NOW.plusSeconds(600), ZoneOffset.UTC), null,
                OffsetDateTime.parse("2026-08-15T11:59:00Z"), OffsetDateTime.parse("2026-08-15T11:59:00Z"));
    }

    private static MfaRecord enabled() {
        return new MfaRecord("usr_1", "enabled", "v1:encrypted", null, OffsetDateTime.ofInstant(NOW.minusSeconds(60), ZoneOffset.UTC),
                OffsetDateTime.parse("2026-08-15T11:59:00Z"), OffsetDateTime.parse("2026-08-15T11:59:00Z"));
    }
}
