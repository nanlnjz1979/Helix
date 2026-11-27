package com.helix.quant.simulator;

import com.helix.quant.backtest.BacktestRunRepository;
import com.helix.quant.backtest.BacktestRunSnapshot;
import com.helix.quant.backtest.BacktestRunStatus;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SimulationEligibilityServiceTest {

    @Test
    void reportsBlockersFromTheFrozenCapabilitySnapshot() {
        BacktestRunRepository runs = mock(BacktestRunRepository.class);
        Map<String, Object> capabilities = Map.of(
                "schemaVersion", "1.0",
                "simulation", Map.of(
                        "supported", false,
                        "stateOwnership", "none",
                        "declaredStateKeys", List.of(),
                        "requiredIndicatorDays", 0,
                        "auxiliaryWarmupDays", 500,
                        "blockers", List.of(Map.of(
                                "code", "STATE_CONTRACT_MISSING",
                                "message", "策略版本未声明 2.0"))));
        when(runs.findByIdForOwner("bt1", "u1")).thenReturn(Optional.of(run(
                BacktestRunStatus.SUCCEEDED, Map.of(
                        "strategyCode", "def initialize(context): pass",
                        "strategyEntryPoint", "qwesdk_callback_v1",
                        "executionCapabilities", capabilities))));

        SimulationEligibility result =
                new SimulationEligibilityService(runs).check("u1", "bt1");

        assertThat(result.eligible()).isFalse();
        assertThat(result.blockers()).extracting(item -> item.get("code"))
                .contains("STATE_CONTRACT_MISSING");
    }

    @Test
    void acceptsAStoredPlatformOwnedCapability() {
        BacktestRunRepository runs = mock(BacktestRunRepository.class);
        Map<String, Object> capabilities = Map.of(
                "schemaVersion", "1.0",
                "simulation", Map.of(
                        "supported", true,
                        "stateContractVersion", "2.0",
                        "stateOwnership", "platform",
                        "declaredStateKeys", List.of(Map.of(
                                "key", "__platform_positions",
                                "role", "positionLedger",
                                "positionsPath", "positions")),
                        "requiredIndicatorDays", 200,
                        "auxiliaryWarmupDays", 500,
                        "blockers", List.of()));
        when(runs.findByIdForOwner("bt1", "u1")).thenReturn(Optional.of(run(
                BacktestRunStatus.SUCCEEDED, Map.of(
                        "strategyCode", "def initialize(context): pass",
                        "strategyEntryPoint", "qwesdk_callback_v1",
                        "executionCapabilities", capabilities))));

        SimulationEligibility result =
                new SimulationEligibilityService(runs).check("u1", "bt1");

        assertThat(result.eligible()).isTrue();
        assertThat(result.stateOwnership()).isEqualTo("platform");
    }

    private static BacktestRunSnapshot run(BacktestRunStatus status,
                                           Map<String, Object> snapshot) {
        return new BacktestRunSnapshot(
                "bt1", "u1", "sv1", status, 100, "result_persisted",
                "idem", snapshot, OffsetDateTime.now());
    }
}
