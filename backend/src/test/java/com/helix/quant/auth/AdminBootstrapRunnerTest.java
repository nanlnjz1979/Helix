package com.helix.quant.auth;

import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationArguments;

import static org.mockito.Mockito.*;

class AdminBootstrapRunnerTest {
    @Test
    void skipsWhenBootstrapIsDisabled() throws Exception {
        AdminBootstrapService service = mock(AdminBootstrapService.class);
        AdminBootstrapRunner runner = new AdminBootstrapRunner(service, false, "", "");

        runner.run(mock(ApplicationArguments.class));

        verifyNoInteractions(service);
    }

    @Test
    void skipsMissingCredentialsAfterBootstrapHasCompleted() throws Exception {
        AdminBootstrapService service = mock(AdminBootstrapService.class);
        when(service.isBootstrapped()).thenReturn(true);
        AdminBootstrapRunner runner = new AdminBootstrapRunner(service, true, "", "");

        runner.run(mock(ApplicationArguments.class));

        verify(service).isBootstrapped();
        verify(service, never()).bootstrap(anyString(), anyString());
    }

    @Test
    void delegatesValidEnabledConfiguration() throws Exception {
        AdminBootstrapService service = mock(AdminBootstrapService.class);
        AdminBootstrapRunner runner = new AdminBootstrapRunner(
                service, true, "admin@example.com", "J7v!q2N#x8L@p4R$z6");

        runner.run(mock(ApplicationArguments.class));

        verify(service).bootstrap("admin@example.com", "J7v!q2N#x8L@p4R$z6");
    }

    @Test
    void skipsOrdinaryBootstrapAfterCompletionEvenWhenCredentialsRemainConfigured() throws Exception {
        AdminBootstrapService service = mock(AdminBootstrapService.class);
        when(service.isBootstrapped()).thenReturn(true);
        AdminBootstrapRunner runner = new AdminBootstrapRunner(
                service, true, "admin@example.com", "J7v!q2N#x8L@p4R$z6");

        runner.run(mock(ApplicationArguments.class));

        verify(service).isBootstrapped();
        verify(service, never()).bootstrap(anyString(), anyString());
    }

    @Test
    void delegatesExplicitRecoveryWithNonce() throws Exception {
        AdminBootstrapService service = mock(AdminBootstrapService.class);
        AdminBootstrapRunner runner = new AdminBootstrapRunner(
                service, true, true, "admin@example.com", "J7v!q2N#x8L@p4R$z6", "reset-2026-08-15");

        runner.run(mock(ApplicationArguments.class));

        verify(service).reset("admin@example.com", "J7v!q2N#x8L@p4R$z6", "reset-2026-08-15");
    }

    @Test
    void rejectsRecoveryWithoutNonce() {
        AdminBootstrapService service = mock(AdminBootstrapService.class);
        AdminBootstrapRunner runner = new AdminBootstrapRunner(
                service, true, true, "admin@example.com", "J7v!q2N#x8L@p4R$z6", "");

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> runner.run(mock(ApplicationArguments.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("nonce");

        verify(service, never()).reset(anyString(), anyString(), anyString());
    }

    @Test
    void failsFastWhenEnabledConfigurationIsIncomplete() {
        AdminBootstrapService service = mock(AdminBootstrapService.class);
        when(service.isBootstrapped()).thenReturn(false);
        AdminBootstrapRunner runner = new AdminBootstrapRunner(service, true, "admin@example.com", "");

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> runner.run(mock(ApplicationArguments.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("管理员 bootstrap");

        verify(service).isBootstrapped();
        verify(service, never()).bootstrap(anyString(), anyString());
    }
}
