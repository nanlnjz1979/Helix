package com.helix.quant.capability;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ExecutionCapabilitiesTest {

    @Test
    void undeclaredStrategyKeepsBacktestButIsNotSimulationEligible() {
        Map<String, Object> capabilities = ExecutionCapabilities.derive(
                Map.of("atrWindow", 20), "def initialize(context): pass", "qwesdk_callback_v1");

        ExecutionCapabilities.Eligibility eligibility =
                ExecutionCapabilities.eligibility(capabilities);

        assertThat(eligibility.supported()).isFalse();
        assertThat(eligibility.stateOwnership()).isEqualTo("none");
        assertThat(eligibility.blockers()).extracting(item -> item.get("code"))
                .contains("STATE_CONTRACT_MISSING");
    }

    @Test
    void platformOwnershipInjectsTheReservedPositionLedger() {
        Map<String, Object> schema = Map.of(
                "strategyEntryPoint", "qwesdk_callback_v1",
                "strategyStateContractVersion", "2.0",
                "stateOwnership", "platform",
                "requiredIndicatorDays", 200);

        Map<String, Object> capabilities = ExecutionCapabilities.derive(
                schema, "def initialize(context): pass", "qwesdk_callback_v1");

        assertThat(ExecutionCapabilities.eligibility(capabilities).supported()).isTrue();
        assertThat(ExecutionCapabilities.declarations(capabilities))
                .extracting(item -> item.get("key"))
                .contains(ExecutionCapabilities.PLATFORM_LEDGER_KEY);
    }

    @Test
    void batchPlanStrategyIsRejectedEvenWithAValidDeclaration() {
        String code = """
                def build_plan(panel, runtime):
                    return panel, runtime.start_date, runtime.end_date

                def main(runtime):
                    return build_plan(None, runtime)
                """;
        Map<String, Object> schema = Map.of(
                "strategyStateContractVersion", "2.0",
                "stateOwnership", "platform",
                "declaredStateKeys", List.of(
                        Map.of("key", "__platform_positions", "role", "positionLedger",
                                "positionsPath", "positions")),
                "requiredIndicatorDays", 200);

        Map<String, Object> capabilities = ExecutionCapabilities.derive(
                schema, code, "qwesdk_script");

        ExecutionCapabilities.Eligibility eligibility =
                ExecutionCapabilities.eligibility(capabilities);
        assertThat(eligibility.supported()).isFalse();
        assertThat(eligibility.blockers()).extracting(item -> item.get("code"))
                .contains("SIMULATION_REQUIRES_DAILY_STEP");
    }

    @Test
    void legacyParameterSchemaIsNormalizedIntoTheNewShape() {
        Map<String, Object> legacy = Map.of(
                "strategyStateContractVersion", "2.0",
                "declaredStateKeys", List.of(
                        Map.of("key", "turtle_state", "role", "positionLedger",
                                "positionsPath", "positions")),
                "requiredIndicatorDays", 200,
                "auxiliaryWarmupDays", 500);

        Map<String, Object> capabilities = ExecutionCapabilities.normalize(
                null, legacy, "def main(runtime): pass", "qwesdk_script");

        assertThat(ExecutionCapabilities.eligibility(capabilities).supported()).isTrue();
        assertThat(ExecutionCapabilities.stateOwnership(capabilities)).isEqualTo("strategy");
        assertThat(ExecutionCapabilities.requiredIndicatorDays(capabilities)).isEqualTo(200);
    }
}
