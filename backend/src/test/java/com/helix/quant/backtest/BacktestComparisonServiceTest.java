package com.helix.quant.backtest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class BacktestComparisonServiceTest {
    private BacktestRunRepository runs;
    private BacktestResultRepository results;
    private BacktestComparisonService service;

    @BeforeEach
    void setUp() {
        runs = mock(BacktestRunRepository.class);
        results = mock(BacktestResultRepository.class);
        service = new BacktestComparisonService(runs, results);
    }

    @Test
    void comparesOwnedSuccessfulRunsAndAlignsCurves() {
        when(runs.findByIdForOwner("bt_left", "user-1")).thenReturn(Optional.of(run("bt_left", Map.of(
                "parameters", Map.of("window", 5),
                "dataset", Map.of("id", "cn-stock", "version", "v1"),
                "currency", "CNY"))));
        when(runs.findByIdForOwner("bt_right", "user-1")).thenReturn(Optional.of(run("bt_right", Map.of(
                "parameters", Map.of("window", 20),
                "dataset", Map.of("id", "cn-stock", "version", "v2"),
                "currency", "CNY"))));
        when(results.findByRunId("bt_left")).thenReturn(Optional.of(result("bt_left",
                Map.of("totalReturn", 0.12), List.of(Map.of("date", "2024-01-02", "normalizedValue", 1.0)))));
        when(results.findByRunId("bt_right")).thenReturn(Optional.of(result("bt_right",
                Map.of("totalReturn", 0.16), List.of(Map.of("date", "2024-01-02", "normalizedValue", 1.0)))));

        BacktestComparison comparison = service.compare("user-1", new CompareBacktestsRequest("bt_left", "bt_right"));

        assertThat(comparison.left().runId()).isEqualTo("bt_left");
        assertThat(comparison.right().summary()).containsEntry("totalReturn", 0.16);
        assertThat(comparison.parameterDiff()).containsKey("parameters.window");
        assertThat(comparison.comparabilityWarnings()).anyMatch(value -> value.contains("数据集"));
        assertThat(comparison.series().get("equityCurve")).asList().hasSize(1);
        verify(runs).findByIdForOwner("bt_left", "user-1");
        verify(runs).findByIdForOwner("bt_right", "user-1");
    }

    @Test
    void rejectsNonSuccessfulRun() {
        when(runs.findByIdForOwner("bt_left", "user-1")).thenReturn(Optional.of(
                run("bt_left", Map.of(), BacktestRunStatus.RUNNING)));

        assertThatThrownBy(() -> service.compare("user-1",
                new CompareBacktestsRequest("bt_left", "bt_right")))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("成功");
        verifyNoInteractions(results);
    }

    @Test
    void preservesNullsForMissingParametersAndCurveDates() {
        when(runs.findByIdForOwner("bt_left", "user-1")).thenReturn(Optional.of(run("bt_left", Map.of(
                "parameters", Map.of("window", 5)))));
        when(runs.findByIdForOwner("bt_right", "user-1")).thenReturn(Optional.of(run("bt_right", Map.of(
                "parameters", Map.of("lookback", 20)))));
        when(results.findByRunId("bt_left")).thenReturn(Optional.of(result("bt_left", Map.of(),
                List.of(Map.of("date", "2024-01-02", "normalizedValue", 1.0)))));
        when(results.findByRunId("bt_right")).thenReturn(Optional.of(result("bt_right", Map.of(),
                List.of(Map.of("date", "2024-01-03", "normalizedValue", 1.1)))));

        BacktestComparison comparison = service.compare("user-1",
                new CompareBacktestsRequest("bt_left", "bt_right"));

        assertThat(comparison.parameterDiff().get("parameters.window"))
                .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsEntry("left", 5)
                .containsEntry("right", null);
        assertThat(comparison.series().get("equityCurve")).asList().hasSize(2);
    }

    @Test
    void readsEnvironmentFieldsUsingTheWorkerRuntimeKeyNames() {
        // 结果 runtime 的键名以 Worker 实际输出为准（qwesdkVersion / datasetManifestHash）。
        // 此前比较用的是 sdkVersion / dataSetVersion——结果里根本没有这两个键，于是
        // environment() 恒为空 Map，「环境差异」一节永远不显示。这条断言守住修复。
        when(runs.findByIdForOwner("bt_left", "user-1")).thenReturn(Optional.of(run("bt_left", Map.of())));
        when(runs.findByIdForOwner("bt_right", "user-1")).thenReturn(Optional.of(run("bt_right", Map.of())));
        when(results.findByRunId("bt_left")).thenReturn(Optional.of(result("bt_left", Map.of(), List.of())));
        when(results.findByRunId("bt_right")).thenReturn(Optional.of(result("bt_right", Map.of(), List.of())));

        BacktestComparison comparison = service.compare("user-1",
                new CompareBacktestsRequest("bt_left", "bt_right"));

        assertThat(comparison.left().environment())
                .containsKeys("qwesdkVersion", "workerImageDigest", "datasetManifestHash");
    }

    private BacktestRunSnapshot run(String runId, Map<String, Object> request) {
        return run(runId, request, BacktestRunStatus.SUCCEEDED);
    }

    private BacktestRunSnapshot run(String runId, Map<String, Object> request, BacktestRunStatus status) {
        return new BacktestRunSnapshot(runId, "user-1", "sv-1", status, 100, "result_persisted",
                "idem-" + runId, request, OffsetDateTime.of(2026, 8, 14, 10, 0, 0, 0, ZoneOffset.UTC));
    }

    private BacktestResult result(String runId, Map<String, Object> summary, List<Map<String, Object>> curve) {
        return new BacktestResult("result-" + runId, runId, "1.0", "succeeded",
                OffsetDateTime.of(2026, 8, 14, 10, 0, 0, 0, ZoneOffset.UTC),
                summary, Map.of("equityCurve", curve), Map.of(), Map.of(
                "qwesdkVersion", "1.0.0", "workerImageDigest", "sha256:test",
                "datasetManifestHash", "sha256:manifest"), "sha256:test");
    }
}
