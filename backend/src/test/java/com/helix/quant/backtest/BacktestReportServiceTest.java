package com.helix.quant.backtest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BacktestReportServiceTest {
    private BacktestReportRepository reports;
    private BacktestRunRepository runs;
    private BacktestResultRepository results;
    private BacktestReportService service;

    @BeforeEach
    void setUp() {
        reports = mock(BacktestReportRepository.class);
        runs = mock(BacktestRunRepository.class);
        results = mock(BacktestResultRepository.class);
        service = new BacktestReportService(reports, runs, results);
    }

    @Test
    void generatesHtmlReportForOwnedSucceededRun() {
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.SUCCEEDED)));
        when(results.findByRunId("bt_1")).thenReturn(Optional.of(result("succeeded")));
        when(reports.findByRunId("bt_1")).thenReturn(Optional.empty());
        when(reports.insert(any(BacktestReport.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BacktestReport report = service.generate("bt_1", "usr_1");

        assertThat(report.status()).isEqualTo(BacktestReportStatus.READY);
        assertThat(report.format()).isEqualTo("html");
        assertThat(report.content()).contains("回测报告", "收益率", "12.00%");
        assertThat(report.content()).doesNotContain("totalReturn");
        assertThat(report.sha256()).startsWith("sha256:");
        verify(reports).insert(any(BacktestReport.class));
    }

    @Test
    void rewritesAnExistingReportInTheCurrentFormat() {
        BacktestReport existing = new BacktestReport("rp_1", "bt_1", "usr_1", "html",
                BacktestReportStatus.READY, "<html>saved</html>", "sha256:x", null,
                OffsetDateTime.now(ZoneOffset.UTC));
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.SUCCEEDED)));
        when(results.findByRunId("bt_1")).thenReturn(Optional.of(result("succeeded")));
        when(reports.findByRunId("bt_1")).thenReturn(Optional.of(existing));
        when(reports.update(any(BacktestReport.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BacktestReport report = service.generate("bt_1", "usr_1");

        assertThat(report.reportId()).isEqualTo("rp_1");
        assertThat(report.content()).contains("收益率", "12.00%");
        verify(reports).update(any(BacktestReport.class));
        verify(reports, never()).insert(any());
    }

    @Test
    void rejectsReportWhenResultIsNotSucceeded() {
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.FAILED)));
        when(results.findByRunId("bt_1")).thenReturn(Optional.of(result("failed")));

        assertThatThrownBy(() -> service.generate("bt_1", "usr_1"))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("成功");
        verify(reports, never()).insert(any(BacktestReport.class));
    }

    @Test
    void returnsOptionalReportOnlyForOwnedRun() {
        BacktestReport existing = new BacktestReport("rp_1", "bt_1", "usr_1", "html",
                BacktestReportStatus.READY, "<html>saved</html>", "sha256:x", null,
                OffsetDateTime.now(ZoneOffset.UTC));
        when(runs.findByIdForOwner("bt_1", "usr_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.SUCCEEDED)));
        when(reports.findByRunId("bt_1")).thenReturn(Optional.of(existing));

        assertThat(service.getForOwner("bt_1", "usr_1")).contains(existing);
        verify(reports).findByRunId("bt_1");
    }

    private BacktestResult result(String status) {
        return new BacktestResult("res_1", "bt_1", "1.0", status,
                OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC),
                Map.of("totalReturn", 0.12, "maxDrawdown", -0.05), Map.of(), Map.of(), Map.of(), "sha256:x");
    }

    private static BacktestRunSnapshot snapshot(BacktestRunStatus status) {
        return new BacktestRunSnapshot("bt_1", "usr_1", "sv_1", status, 100,
                status.name().toLowerCase(), "idem", Map.of(), OffsetDateTime.now(ZoneOffset.UTC),
                new BigDecimal("7"), new BigDecimal("7"), 1, OffsetDateTime.now(ZoneOffset.UTC));
    }
}
