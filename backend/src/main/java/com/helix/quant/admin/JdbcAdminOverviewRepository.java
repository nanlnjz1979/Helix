package com.helix.quant.admin;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Repository
public class JdbcAdminOverviewRepository implements AdminOverviewRepository {
    private final JdbcOperations jdbc;

    public JdbcAdminOverviewRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Aggregates load(OffsetDateTime now) {
        try {
            long total = count("SELECT COUNT(*) FROM backtest_runs");
            Map<String, Long> statuses = statusCounts();
            long queued = count("SELECT COUNT(*) FROM backtest_runs WHERE status IN ('created','submitting','queued')");
            long failed = count("SELECT COUNT(*) FROM backtest_runs WHERE status = 'failed' AND created_at >= ?", now.minusHours(24));
            long timedOut = count("SELECT COUNT(*) FROM backtest_runs WHERE status = 'timed_out' AND created_at >= ?", now.minusHours(24));
            long pending = count("SELECT COUNT(*) FROM outbox_events WHERE status = 'pending'");
            long outboxFailed = count("SELECT COUNT(*) FROM outbox_events WHERE status = 'failed'");
            OffsetDateTime oldest = jdbc.query("SELECT MIN(created_at) AS oldest_pending_at FROM outbox_events WHERE status = 'pending'",
                    (rs, row) -> rs.getObject("oldest_pending_at", OffsetDateTime.class)).stream()
                    .filter(Objects::nonNull).findFirst().orElse(null);
            BigDecimal held = jdbc.query("SELECT COALESCE(SUM(held_balance), 0) AS held_points FROM points_accounts",
                    (rs, row) -> rs.getBigDecimal("held_points")).stream().findFirst().orElse(BigDecimal.ZERO);
            long unreconciled = count("SELECT COUNT(*) FROM backtest_runs r LEFT JOIN points_settlements s ON s.run_id = r.run_id "
                    + "WHERE r.status IN ('succeeded','failed','timed_out','cancelled') AND r.quoted_points > 0 AND s.run_id IS NULL");
            long failedResults = count("SELECT COUNT(*) FROM backtest_results WHERE status = 'failed' AND generated_at >= ?", now.minusHours(24));
            long warnings = count("SELECT COUNT(*) FROM backtest_results WHERE status = 'succeeded' AND generated_at >= ? "
                    + "AND COALESCE(warnings_json, '{}'::jsonb) <> '{}'::jsonb", now.minusHours(24));
            return new Aggregates(total, queued, statuses, failed, timedOut, pending, outboxFailed, oldest,
                    held, unreconciled, failedResults, warnings);
        } catch (DataAccessException exception) {
            throw new AdminOverviewUnavailableException(exception);
        }
    }

    private long count(String sql, OffsetDateTime... args) {
        Number value = args.length == 0
                ? jdbc.queryForObject(sql, Number.class)
                : jdbc.queryForObject(sql, Number.class, (Object[]) args);
        return value == null ? 0L : value.longValue();
    }

    private Map<String, Long> statusCounts() {
        List<Map.Entry<String, Long>> rows = jdbc.query(
                "SELECT status, COUNT(*) AS count FROM backtest_runs GROUP BY status ORDER BY status",
                (rs, row) -> Map.entry(rs.getString("status"), rs.getLong("count")));
        Map<String, Long> result = new LinkedHashMap<>();
        if (rows != null) rows.forEach(entry -> result.put(entry.getKey(), entry.getValue()));
        return result;
    }
}
