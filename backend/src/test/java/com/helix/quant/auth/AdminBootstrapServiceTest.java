package com.helix.quant.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class AdminBootstrapServiceTest {
    private JdbcOperations jdbc;
    private UserRepository users;
    private PasswordService passwords;
    private SessionRepository sessions;
    private PasswordChangeChallengeRepository passwordChangeChallenges;
    private AdminBootstrapService service;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcOperations.class);
        users = mock(UserRepository.class);
        passwords = mock(PasswordService.class);
        sessions = mock(SessionRepository.class);
        passwordChangeChallenges = mock(PasswordChangeChallengeRepository.class);
        service = new AdminBootstrapService(
                jdbc,
                users,
                passwords,
                Clock.fixed(Instant.parse("2026-08-15T12:00:00Z"), ZoneOffset.UTC),
                sessions, passwordChangeChallenges);
    }

    @Test
    void createsTheFirstAdminWithHashedPasswordAndAdminCategory() {
        when(jdbc.queryForObject(contains("COUNT(*)"), eq(Integer.class))).thenReturn(1);
        when(jdbc.queryForObject(contains("bootstrapped_at"), eq(OffsetDateTime.class))).thenReturn(null);
        when(jdbc.queryForObject(contains("COUNT(*)"), eq(Long.class))).thenReturn(0L);
        when(users.findByEmail("admin@example.com")).thenReturn(Optional.empty());
        when(jdbc.queryForObject(contains("member_categories"), eq(String.class))).thenReturn("cat_admin");
        when(passwords.hash("J7v!q2N#x8L@p4R$z6")).thenReturn("bcrypt-hash");
        when(users.insert(any(UserRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        String userId = service.bootstrap(" Admin@Example.com ", "J7v!q2N#x8L@p4R$z6");

        assertThat(userId).startsWith("usr_");
        verify(passwords).hash("J7v!q2N#x8L@p4R$z6");
        verify(users).insert(argThat(user -> user.email().equals("admin@example.com")
                && user.passwordHash().equals("bcrypt-hash")
                && user.status().equals("active")));
        verify(jdbc).update(contains("user_member_categories"), eq(userId), eq("cat_admin"));
        verify(jdbc).update(contains("ADMIN_BOOTSTRAP"), anyString(), eq(userId), eq("admin@example.com"));
        verify(jdbc).update(contains("bootstrapped_at"));
    }

    @Test
    void rejectsBootstrapWhenProtectedAdminAlreadyExists() {
        when(jdbc.queryForObject(contains("COUNT(*)"), eq(Integer.class))).thenReturn(1);
        when(jdbc.queryForObject(contains("bootstrapped_at"), eq(OffsetDateTime.class)))
                .thenReturn(OffsetDateTime.parse("2026-08-15T12:00:00Z"));

        assertThatThrownBy(() -> service.bootstrap("admin@example.com", "J7v!q2N#x8L@p4R$z6"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("bootstrap 已完成");

        verifyNoInteractions(users, passwords);
    }

    @Test
    void rejectsBootstrapWhenEmailAlreadyExists() {
        when(jdbc.queryForObject(contains("COUNT(*)"), eq(Integer.class))).thenReturn(1);
        when(jdbc.queryForObject(contains("bootstrapped_at"), eq(OffsetDateTime.class))).thenReturn(null);
        when(jdbc.queryForObject(contains("COUNT(*)"), eq(Long.class))).thenReturn(0L);
        when(users.findByEmail("admin@example.com"))
                .thenReturn(Optional.of(new UserRecord("usr_existing", "admin@example.com", "hash", "active", null)));

        assertThatThrownBy(() -> service.bootstrap("admin@example.com", "J7v!q2N#x8L@p4R$z6"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("邮箱已存在");

        verify(passwords, never()).hash(anyString());
        verify(users, never()).insert(any());
    }

    @Test
    void rejectsShortBootstrapPassword() {
        assertThatThrownBy(() -> service.bootstrap("admin@example.com", "short"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("16-128");

        verifyNoInteractions(jdbc, users, passwords);
    }

    @Test
    void doesNotUpdateAnExistingPasswordWhenBootstrapIsRepeated() {
        when(jdbc.queryForObject(contains("COUNT(*)"), eq(Integer.class))).thenReturn(1);
        when(jdbc.queryForObject(contains("bootstrapped_at"), eq(OffsetDateTime.class)))
                .thenReturn(OffsetDateTime.parse("2026-08-15T12:00:00Z"));

        assertThatThrownBy(() -> service.bootstrap("admin@example.com", "D3m!o9V#r2K@x7P$w5"))
                .isInstanceOf(IllegalStateException.class);

        verify(passwords, never()).hash(anyString());
        verify(jdbc, never()).update(contains("password"));
    }

    @Test
    void rejectsPasswordContainingCommonOrAccountInformation() {
        assertThatThrownBy(() -> service.bootstrap("admin@example.com", "admin-password-123456"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("常见密码");

        verifyNoInteractions(jdbc, users, passwords);
    }

    @Test
    void recoversExistingProtectedAdminWithoutDeletingTheUser() {
        when(jdbc.queryForObject(contains("COUNT(*)"), eq(Integer.class))).thenReturn(1);
        when(jdbc.queryForObject(contains("bootstrapped_at"), eq(OffsetDateTime.class)))
                .thenReturn(OffsetDateTime.parse("2026-08-15T12:00:00Z"));
        when(jdbc.queryForObject(contains("last_reset_nonce"), eq(String.class))).thenReturn(null);
        when(jdbc.query(anyString(), any(org.springframework.jdbc.core.RowMapper.class)))
                .thenReturn(java.util.List.of(new UserRecord("usr_existing", "old@example.com", "old-hash", "active", false, null, null)));
        when(users.findByEmail("admin@example.com")).thenReturn(Optional.empty());
        when(passwords.hash("J7v!q2N#x8L@p4R$z6")).thenReturn("new-hash");

        String userId = service.reset("admin@example.com", "J7v!q2N#x8L@p4R$z6", "reset-2026-08-15");

        assertThat(userId).isEqualTo("usr_existing");
        verify(users).updateCredentials("usr_existing", "admin@example.com", "new-hash", true, null);
        verify(users, never()).insert(any());
        verify(sessions).revokeAllForUser("usr_existing", "admin_bootstrap_reset");
        verify(passwordChangeChallenges).revokeAllForUser("usr_existing");
        verify(jdbc).update(contains("last_reset_nonce"), eq("reset-2026-08-15"));
        verify(jdbc).update(contains("ADMIN_BOOTSTRAP_RESET"), anyString(), eq("usr_existing"), eq("admin@example.com"));
    }

    @Test
    void doesNotRepeatRecoveryForTheSameNonce() {
        when(jdbc.queryForObject(contains("COUNT(*)"), eq(Integer.class))).thenReturn(1);
        when(jdbc.queryForObject(contains("bootstrapped_at"), eq(OffsetDateTime.class)))
                .thenReturn(OffsetDateTime.parse("2026-08-15T12:00:00Z"));
        when(jdbc.queryForObject(contains("last_reset_nonce"), eq(String.class))).thenReturn("reset-2026-08-15");

        assertThat(service.reset("admin@example.com", "J7v!q2N#x8L@p4R$z6", "reset-2026-08-15"))
                .isEqualTo("already-reset");

        verifyNoInteractions(users, passwords, sessions);
    }
}
