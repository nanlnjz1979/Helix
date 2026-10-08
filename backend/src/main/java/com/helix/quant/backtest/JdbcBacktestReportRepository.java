package com.helix.quant.backtest;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * {@link BacktestReportRepository} 的 JDBC 实现，操作 {@code backtest_reports} 表（每 run 一条）。
 * {@code insert} 在唯一键冲突时回查已有报告返回（幂等）；{@code update} 按 report_id 覆盖内容与状态。
 */
@Repository
public class JdbcBacktestReportRepository implements BacktestReportRepository {
    private final JdbcOperations jdbc;

    public JdbcBacktestReportRepository(JdbcOperations jdbc) { this.jdbc = jdbc; }

    @Override
    public Optional<BacktestReport> findByRunId(String runId) {
        return jdbc.query("SELECT report_id, run_id, owner_id, format, status, content, sha256, error_message, generated_at FROM backtest_reports WHERE run_id = ?",
                (rs, row) -> new BacktestReport(rs.getString("report_id"), rs.getString("run_id"), rs.getString("owner_id"),
                        rs.getString("format"), BacktestReportStatus.valueOf(rs.getString("status")), rs.getString("content"),
                        rs.getString("sha256"), rs.getString("error_message"), rs.getObject("generated_at", OffsetDateTime.class)), runId)
                .stream().findFirst();
    }

    @Override
    public BacktestReport insert(BacktestReport report) {
        try {
            jdbc.update("INSERT INTO backtest_reports(report_id, run_id, owner_id, format, status, content, sha256, error_message, generated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    report.reportId(), report.runId(), report.ownerId(), report.format(), report.status().name(), report.content(),
                    report.sha256(), report.errorMessage(), report.generatedAt());
            return report;
        } catch (DuplicateKeyException duplicate) {
            return findByRunId(report.runId()).orElseThrow(() -> duplicate);
        }
    }

    @Override
    public BacktestReport update(BacktestReport report) {
        jdbc.update("UPDATE backtest_reports SET format = ?, status = ?, content = ?, sha256 = ?, error_message = ?, generated_at = ? WHERE report_id = ?",
                report.format(), report.status().name(), report.content(), report.sha256(), report.errorMessage(),
                report.generatedAt(), report.reportId());
        return report;
    }
}
