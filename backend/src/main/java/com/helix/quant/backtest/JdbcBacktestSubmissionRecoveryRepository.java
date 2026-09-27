package com.helix.quant.backtest;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class JdbcBacktestSubmissionRecoveryRepository implements BacktestSubmissionRecoveryRepository {
    private final JdbcOperations jdbc;

    public JdbcBacktestSubmissionRecoveryRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<String> findEligibleRunIds(int limit) {
        int boundedLimit = Math.max(1, Math.min(limit, 1000));
        return jdbc.query(
                "SELECT r.run_id FROM backtest_runs r "
                        + "JOIN outbox_events o ON o.aggregate_id = r.run_id "
                        + "JOIN backtest_concurrency_leases l ON l.run_id = r.run_id "
                        + "WHERE r.status IN ('created', 'submitting', 'cancelling') AND r.celery_task_id IS NULL "
                        + "AND o.aggregate_type = 'backtest_run' "
                        + "AND o.event_type = 'BACKTEST_SUBMIT_REQUESTED' AND o.status = 'failed' "
                        + "AND l.status = 'HELD' GROUP BY r.run_id, r.created_at "
                        + "ORDER BY r.created_at, r.run_id LIMIT ?",
                (rs, rowNum) -> rs.getString("run_id"), boundedLimit);
    }
}
