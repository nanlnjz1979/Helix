package com.helix.quant.simulator;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SimulatorParityContractTest {

    @Test
    void fingerprintsUseFrozenPrimaryAndSortedAuxiliaryIdentity() {
        Map<String, Object> dataset = new LinkedHashMap<>();
        dataset.put("id", "d");
        dataset.put("frozenSourceVersion", "v");
        dataset.put("frozenManifestHash", "h");
        dataset.put("auxiliaryComponents", List.of(
                Map.of("role", "marketIndexDaily", "id", "m", "version", "2", "manifestHash", "mh2"),
                Map.of("role", "financialMetrics", "id", "f", "version", "3", "manifestHash", "mh3"),
                Map.of("role", "indexConstituents", "id", "i", "version", "1", "manifestHash", "mh1")));

        assertThat(SimulatorParityContract.datasetFingerprint(dataset)).isEqualTo("d@v@h");
        assertThat(SimulatorParityContract.auxiliaryFingerprint(dataset)).isEqualTo(
                "indexConstituents@i@1@mh1|marketIndexDaily@m@2@mh2");
    }

    @Test
    void initialContextIsFlatAndInitializesTheDeclaredPositionLedger() {
        Map<String, Object> capabilities = capabilities();
        List<Map<String, Object>> declarations = SimulatorParityContract.validateDeclarations(capabilities);
        Map<String, Object> frozenInputs = Map.of(
                "frozenParameters", Map.of("beforeStartDays", 300, "entryWindow", 20),
                "frozenSymbols", List.of("000001", "000002"),
                "priceWarmupStartDate", "2023-03-08",
                "benchmark", "000300.SH",
                "executionAdjustmentMode", "none",
                "datasetFingerprint", "V@1@sha256:x",
                "auxiliaryFingerprint", "");

        Map<String, Object> context = SimulatorParityContract.initialStrategyContext(
                declarations,
                SimulatorParityContract.requiredIndicatorDays(capabilities),
                SimulatorParityContract.auxiliaryWarmupDays(capabilities),
                frozenInputs);

        assertThat(context)
                .containsEntry("contextStateVersion", "2.0")
                .containsEntry("requiredIndicatorDays", 200)
                .containsEntry("auxiliaryWarmupDays", 500)
                .containsEntry("priceWarmupStartDate", "2023-03-08")
                .containsEntry("datasetFingerprint", "V@1@sha256:x");
        assertThat(context.get("turtle_state")).isEqualTo(Map.of("positions", Map.of()));
    }

    @Test
    void rejectsMissingContractVersion() {
        Map<String, Object> capabilities = new LinkedHashMap<>(capabilities());
        capabilities.remove("strategyStateContractVersion");

        assertThatThrownBy(() -> SimulatorParityContract.validateDeclarations(capabilities))
                .isInstanceOf(SimulatorValidationException.class)
                .hasMessageContaining("strategyStateContractVersion");
    }

    @Test
    void rejectsDeclarationsWithoutExactlyOnePositionLedger() {
        Map<String, Object> capabilities = new LinkedHashMap<>(capabilities());
        capabilities.put("declaredStateKeys", List.of(Map.of(
                "key", "custom_state", "role", "custom", "positionsPath", "positions")));

        assertThatThrownBy(() -> SimulatorParityContract.validateDeclarations(capabilities))
                .isInstanceOf(SimulatorValidationException.class)
                .hasMessageContaining("positionLedger");
    }

    @Test
    void rejectsMissingRequiredIndicatorDays() {
        Map<String, Object> capabilities = new LinkedHashMap<>(capabilities());
        capabilities.remove("requiredIndicatorDays");

        assertThatThrownBy(() -> SimulatorParityContract.requiredIndicatorDays(capabilities))
                .isInstanceOf(SimulatorValidationException.class)
                .hasMessageContaining("requiredIndicatorDays");
    }

    private static Map<String, Object> capabilities() {
        return Map.of(
                "strategyStateContractVersion", "2.0",
                "declaredStateKeys", List.of(Map.of(
                        "key", "turtle_state",
                        "role", "positionLedger",
                        "positionsPath", "positions")),
                "requiredIndicatorDays", 200,
                "auxiliaryWarmupDays", 500);
    }
}
