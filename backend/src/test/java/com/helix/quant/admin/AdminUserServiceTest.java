package com.helix.quant.admin;

import com.helix.quant.auth.UserRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminUserServiceTest {
    private static final OffsetDateTime CREATED = OffsetDateTime.parse("2026-08-01T00:00:00Z");
    private AdminUserRepository repository;
    private AdminUserAudit audit;
    private AdminPasswordResetPort passwordReset;
    private AdminUserService service;

    @BeforeEach
    void setUp() {
        repository = mock(AdminUserRepository.class);
        audit = mock(AdminUserAudit.class);
        passwordReset = mock(AdminPasswordResetPort.class);
        service = new AdminUserService(repository, audit, passwordReset);
    }

    @Test
    void changesStatusAndWritesOnlyNonSecretSummary() {
        AdminUserDetail before = detail("usr_2", "alice@example.com", "active", "USER");
        AdminUserDetail after = detail("usr_2", "alice@example.com", "disabled", "USER");
        when(repository.findDetail("usr_2")).thenReturn(Optional.of(before), Optional.of(after));
        when(repository.updateStatus("usr_2", "disabled")).thenReturn(1);

        AdminUserDetail result = service.changeStatus("usr_admin", "usr_2",
                new AdminUserStatusRequest("disabled", "abuse review"));

        assertThat(result.status()).isEqualTo("disabled");
        verify(audit).record(eq("usr_admin"), eq("ADMIN_USER_STATUS_CHANGED"), eq("usr_2"),
                eq("abuse review"), eq("SUCCESS"), contains("active"), contains("disabled"));
        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString(),
                contains("password"), anyString());
    }

    @Test
    void rejectsDisablingTheLastActiveAdministrator() {
        AdminUserDetail admin = detail("usr_admin", "admin@example.com", "active", "ADMIN");
        when(repository.findDetail("usr_admin")).thenReturn(Optional.of(admin));
        when(repository.countActiveAdmins()).thenReturn(1);

        assertThatThrownBy(() -> service.changeStatus("usr_other", "usr_admin",
                new AdminUserStatusRequest("disabled", "maintenance")))
                .isInstanceOf(AdminUserProtectedException.class);

        verify(repository, never()).updateStatus(anyString(), anyString());
        verifyNoInteractions(audit);
    }

    @Test
    void rejectsDisablingTheActingAdministrator() {
        AdminUserDetail admin = detail("usr_admin", "admin@example.com", "active", "ADMIN");
        when(repository.findDetail("usr_admin")).thenReturn(Optional.of(admin));

        assertThatThrownBy(() -> service.changeStatus("usr_admin", "usr_admin",
                new AdminUserStatusRequest("disabled", "maintenance")))
                .isInstanceOf(AdminUserProtectedException.class);

        verifyNoInteractions(repository, audit);
    }

    @Test
    void revokesTargetSessionsAndReturnsCountButProtectsCurrentAdminSession() {
        when(repository.findDetail("usr_2")).thenReturn(Optional.of(detail("usr_2", "alice@example.com", "active", "USER")));
        when(repository.revokeActiveSessions("usr_2", "admin revoke")).thenReturn(3);

        assertThat(service.revokeSessions("usr_admin", "usr_2", "admin revoke").revokedCount()).isEqualTo(3);
        verify(audit).record(eq("usr_admin"), eq("ADMIN_USER_SESSIONS_REVOKED"), eq("usr_2"),
                eq("admin revoke"), eq("SUCCESS"), anyString(), contains("revokedCount"));

        assertThatThrownBy(() -> service.revokeSessions("usr_admin", "usr_admin", "rotate sessions"))
                .isInstanceOf(AdminUserProtectedException.class);
    }

    @Test
    void requestsPasswordResetWithoutReturningOrAuditingSecret() {
        when(repository.findDetail("usr_2")).thenReturn(Optional.of(detail("usr_2", "alice@example.com", "active", "USER")));

        assertThat(service.requestPasswordReset("usr_admin", "usr_2", "support request").accepted()).isTrue();

        verify(passwordReset).request("usr_admin", "usr_2", "support request");
        verify(audit).record(eq("usr_admin"), eq("ADMIN_USER_PASSWORD_RESET_REQUESTED"), eq("usr_2"),
                eq("support request"), eq("SUCCESS"), eq("{}"), contains("accepted"));
    }

    @Test
    void requiresAReasonForMutatingActions() {
        when(repository.findDetail("usr_2")).thenReturn(Optional.of(detail("usr_2", "alice@example.com", "active", "USER")));

        assertThatThrownBy(() -> service.changeStatus("usr_admin", "usr_2",
                new AdminUserStatusRequest("disabled", " ")))
                .isInstanceOf(AdminUserValidationException.class);
        assertThatThrownBy(() -> service.revokeSessions("usr_admin", "usr_2", " "))
                .isInstanceOf(AdminUserValidationException.class);
        assertThatThrownBy(() -> service.resetMfa("usr_admin", "usr_2", " "))
                .isInstanceOf(AdminUserValidationException.class);
    }

    @Test
    void resetsTargetMfaAndAuditsWithoutReturningSensitiveMaterial() {
        when(repository.findDetail("usr_2")).thenReturn(Optional.of(detail("usr_2", "alice@example.com", "active", "USER")));
        when(repository.resetMfa("usr_2", "lost authenticator")).thenReturn(2);

        assertThat(service.resetMfa("usr_admin", "usr_2", "lost authenticator").accepted()).isTrue();

        verify(repository).resetMfa("usr_2", "lost authenticator");
        verify(audit).record(eq("usr_admin"), eq("ADMIN_USER_MFA_RESET"), eq("usr_2"),
                eq("lost authenticator"), eq("SUCCESS"), eq("{}"), contains("accepted"));
        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString(),
                contains("secret"), anyString());
    }

    @Test
    void protectsTheActingAdministratorFromMfaReset() {
        assertThatThrownBy(() -> service.resetMfa("usr_admin", "usr_admin", "lost authenticator"))
                .isInstanceOf(AdminUserProtectedException.class);
        verifyNoInteractions(repository, audit);
    }

    private static AdminUserDetail detail(String id, String email, String status, String role) {
        return new AdminUserDetail(id, email, status, role, null, false, 2, 5, CREATED, CREATED,
                null, null, List.of(), List.of());
    }
}
