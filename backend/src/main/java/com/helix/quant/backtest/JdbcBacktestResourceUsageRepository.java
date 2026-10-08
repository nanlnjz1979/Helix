package com.helix.quant.backtest;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * {@link BacktestResourceUsageRepository} 的 JDBC 实现，操作 {@code backtest_resource_usage} 表（每 run 一条）。
 * {@code upsert} 用 COALESCE 保留已有非空值、仅补空缺字段（多次回传可逐字段补齐），并刷新 recorded_at。
 */
@Repository
public class JdbcBacktestResourceUsageRepository implements BacktestResourceUsageRepository {
    private final JdbcOperations jdbc;

    public JdbcBacktestResourceUsageRepository(JdbcOperations jdbc) { this.jdbc = jdbc; }

    @Override
    @Transactional
    public void upsert(BacktestResourceUsage usage) {
        if (usage == null || !usage.hasValues()) return;
        jdbc.update("INSERT INTO backtest_resource_usage(run_id, owner_id, cpu_seconds, peak_memory_bytes, duration_ms, "
                        + "output_bytes, sdk_version, worker_image_digest) VALUES (?, ?, ?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT (run_id) DO UPDATE SET "
                        + "cpu_seconds = COALESCE(backtest_resource_usage.cpu_seconds, EXCLUDED.cpu_seconds), "
                        + "peak_memory_bytes = COALESCE(backtest_resource_usage.peak_memory_bytes, EXCLUDED.peak_memory_bytes), "
                        + "duration_ms = COALESCE(backtest_resource_usage.duration_ms, EXCLUDED.duration_ms), "
                        + "output_bytes = COALESCE(backtest_resource_usage.output_bytes, EXCLUDED.output_bytes), "
                        + "sdk_version = COALESCE(backtest_resource_usage.sdk_version, EXCLUDED.sdk_version), "
                        + "worker_image_digest = COALESCE(backtest_resource_usage.worker_image_digest, EXCLUDED.worker_image_digest), "
                        + "recorded_at = CURRENT_TIMESTAMP",
                usage.runId(), usage.ownerId(), usage.cpuSeconds(), usage.peakMemoryBytes(), usage.durationMs(),
                usage.outputBytes(), usage.sdkVersion(), usage.workerImageDigest());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BacktestResourceUsage> findForOwner(String ownerId, String runId) {
        return jdbc.query("SELECT run_id, owner_id, cpu_seconds, peak_memory_bytes, duration_ms, output_bytes, "
                        + "sdk_version, worker_image_digest, recorded_at FROM backtest_resource_usage "
                        + "WHERE owner_id = ? AND run_id = ?", this::mapOne, ownerId, runId).stream().findFirst();
    }

    private BacktestResourceUsage mapOne(ResultSet rs, int rowNum) throws SQLException {
        return new BacktestResourceUsage(rs.getString("run_id"), rs.getString("owner_id"),
                rs.getBigDecimal("cpu_seconds"), rs.getObject("peak_memory_bytes", Long.class),
                rs.getObject("duration_ms", Long.class), rs.getObject("output_bytes", Long.class),
                rs.getString("sdk_version"), rs.getString("worker_image_digest"),
                rs.getObject("recorded_at", OffsetDateTime.class));
    }
}
