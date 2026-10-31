package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class BacktestQualityServiceTest {
    private BacktestRunRepository runs;
    private BacktestResultRepository results;
    private BacktestQualityService service;

    @BeforeEach
    void setUp() {
        runs = mock(BacktestRunRepository.class);
        results = mock(BacktestResultRepository.class);
        service = new BacktestQualityService(runs, results);
    }

    @Test
    void returnsPassedReportWhenSucceededResultHasNoWarnings() {
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.SUCCEEDED)));
        when(results.findByRunId("bt_1")).thenReturn(Optional.of(result("succeeded", Map.of())));

        BacktestQualityReport report = service.getForOwner("bt_1", "usr_1").orElseThrow();

        assertThat(report.qualityStatus()).isEqualTo("passed");
        assertThat(report.totalCount()).isZero();
        assertThat(report.alerts()).isEmpty();
        assertThat(report.datasetVersion()).isEqualTo("2026.08");
        assertThat(report.manifestHash()).isEqualTo("sha256:manifest");
    }

    @Test
    void normalizesWarningAndBlockingAlertsWithStructuredFields() {
        Map<String, Object> warnings = new LinkedHashMap<>();
        warnings.put("MISSING_DAYS", "缺失交易日");
        warnings.put("PRICE_GAP", Map.of(
                "severity", "critical", "message", "价格存在异常跳变", "impact", "影响收益率",
                "symbols", List.of("000001.SZ"), "dates", List.of("2026-08-01")));
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.SUCCEEDED)));
        when(results.findByRunId("bt_1")).thenReturn(Optional.of(result("succeeded", warnings)));

        BacktestQualityReport report = service.getForOwner("bt_1", "usr_1").orElseThrow();

        assertThat(report.qualityStatus()).isEqualTo("blocked");
        assertThat(report.totalCount()).isEqualTo(2);
        assertThat(report.warningCount()).isEqualTo(1);
        assertThat(report.blockingCount()).isEqualTo(1);
        assertThat(report.alerts()).extracting(BacktestQualityAlert::code)
                .containsExactly("MISSING_DAYS", "PRICE_GAP");
        assertThat(report.alerts().get(1).severity()).isEqualTo("blocking");
        assertThat(report.alerts().get(1).symbols()).containsExactly("000001.SZ");
    }

    @Test
    void marksFailedResultQualityUnavailable() {
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.FAILED)));
        when(results.findByRunId("bt_1")).thenReturn(Optional.of(result("failed", Map.of("DATA", "不可用"))));

        BacktestQualityReport report = service.getForOwner("bt_1", "usr_1").orElseThrow();

        assertThat(report.executionStatus()).isEqualTo("failed");
        assertThat(report.qualityStatus()).isEqualTo("unavailable");
        assertThat(report.alerts()).isEmpty();
    }

    @Test
    void returnsEmptyWhenResultIsNotPersisted() {
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.PERSISTING)));
        when(results.findByRunId("bt_1")).thenReturn(Optional.empty());

        assertThat(service.getForOwner("bt_1", "usr_1")).isEmpty();
    }

    @Test
    void returnsUnavailableWhenTerminalRunHasNoResult() {
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.FAILED)));
        when(results.findByRunId("bt_1")).thenReturn(Optional.empty());

        BacktestQualityReport report = service.getForOwner("bt_1", "usr_1").orElseThrow();

        assertThat(report.executionStatus()).isEqualTo("failed");
        assertThat(report.qualityStatus()).isEqualTo("unavailable");
    }

    @Test
    void rejectsMissingOwner() {
        assertThatThrownBy(() -> service.getForOwner("bt_1", ""))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("认证主体");
        verifyNoInteractions(runs, results);
    }

    private BacktestResult result(String status, Map<String, Object> warnings) {
        return new BacktestResult("res_1", "bt_1", "1.0", status,
                OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC),
                Map.of(), Map.of(), warnings, Map.of(), "sha256:x");
    }

    private static BacktestRunSnapshot snapshot(BacktestRunStatus status) {
        Map<String, Object> dataset = new LinkedHashMap<>();
        dataset.put("version", "2026.08");
        dataset.put("manifestHash", "sha256:manifest");
        return new BacktestRunSnapshot("bt_1", "usr_1", "sv_1", status, 100,
                status.name().toLowerCase(), "idem", Map.of("dataset", dataset),
                OffsetDateTime.now(ZoneOffset.UTC), BigDecimal.ZERO, BigDecimal.ZERO, 1, null);
    }
}
