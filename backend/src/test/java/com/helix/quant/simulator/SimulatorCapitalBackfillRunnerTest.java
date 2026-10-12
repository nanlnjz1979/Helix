package com.helix.quant.simulator;

import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 一次性回填任务的门槛与用户范围选择。 */
class SimulatorCapitalBackfillRunnerTest {
    private final SimulatorCapitalService capital = mock(SimulatorCapitalService.class);
    private final SimulatorSessionRepository sessions = mock(SimulatorSessionRepository.class);

    @Test
    void requiresExplicitConfirmationBeforeBackfill() {
        SimulatorCapitalBackfillRunner runner = new SimulatorCapitalBackfillRunner(
                capital, sessions, true, "wrong", "", true);

        assertThatThrownBy(() -> runner.run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("确认");
        verifyNoInteractions(capital, sessions);
    }

    @Test
    void backfillsEveryOwnerThatHasSessionsWhenNoUserIsConfigured() {
        when(sessions.listOwnerIds(500)).thenReturn(List.of("owner-1", "owner-2"));
        when(capital.backfillLedger(anyString(), anyBoolean())).thenReturn(result());
        SimulatorCapitalBackfillRunner runner = new SimulatorCapitalBackfillRunner(
                capital, sessions, true, "BACKFILL_CAPITAL_LEDGER", "", true);

        runner.run(new DefaultApplicationArguments());

        verify(capital).backfillLedger("owner-1", true);
        verify(capital).backfillLedger("owner-2", true);
    }

    @Test
    void backfillsOnlyTheConfiguredUserAndHonoursDryRunOff() {
        // 必须打桩：mock 默认返回 null，report() 会直接 NPE
        when(capital.backfillLedger("owner-9", false)).thenReturn(result());
        SimulatorCapitalBackfillRunner runner = new SimulatorCapitalBackfillRunner(
                capital, sessions, true, "BACKFILL_CAPITAL_LEDGER", "owner-9", false);

        runner.run(new DefaultApplicationArguments());

        verify(sessions, never()).listOwnerIds(anyInt());
        verify(capital).backfillLedger("owner-9", false);
    }

    private static SimulatorCapitalBackfillResult result() {
        return new SimulatorCapitalBackfillResult(true, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, List.of());
    }
}
