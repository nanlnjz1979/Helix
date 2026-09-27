package com.helix.quant.backtest;

import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class BacktestSubmissionRecoveryRunnerTest {
    @Test
    void requiresExplicitConfirmationBeforeRecovery() {
        BacktestSubmissionRecoveryRepository repository = mock(BacktestSubmissionRecoveryRepository.class);
        BacktestSubmissionFailureService failures = mock(BacktestSubmissionFailureService.class);
        BacktestSubmissionRecoveryRunner runner = new BacktestSubmissionRecoveryRunner(
                repository, failures, true, "wrong", 100);

        assertThatThrownBy(() -> runner.run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("确认");
        verifyNoInteractions(repository, failures);
    }

    @Test
    void repairsOnlyRepositoryCandidatesAndUsesFailureCleanupService() throws Exception {
        BacktestSubmissionRecoveryRepository repository = mock(BacktestSubmissionRecoveryRepository.class);
        BacktestSubmissionFailureService failures = mock(BacktestSubmissionFailureService.class);
        when(repository.findEligibleRunIds(100)).thenReturn(List.of("bt_1", "bt_2"));
        BacktestSubmissionRecoveryRunner runner = new BacktestSubmissionRecoveryRunner(
                repository, failures, true, "RECOVER_FAILED_SUBMISSIONS", 100);

        runner.run(new DefaultApplicationArguments());

        verify(failures).fail("bt_1", "historical_submission_failure_recovery");
        verify(failures).fail("bt_2", "historical_submission_failure_recovery");
    }
}
