package com.helix.quant.entitlement;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Repository
public class JdbcBacktestQuotaRepository implements BacktestQuotaRepository {
    private final JdbcOperations jdbc;

    public JdbcBacktestQuotaRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public BacktestQuotaReservation reserve(String ownerId, String runId, Long maxConcurrent,
                                             Long maxDaily, LocalDate usageDate) {
        List<LeaseRow> existing = jdbc.query(
                "SELECT usage_date FROM backtest_concurrency_leases WHERE run_id = ? AND owner_id = ? AND status = 'HELD'",
                (rs, rowNum) -> new LeaseRow(rs.getObject("usage_date", LocalDate.class)), runId, ownerId);
        if (!existing.isEmpty()) {
            return currentReservation(runId, existing.get(0).usageDate(), maxConcurrent, maxDaily, ownerId, usageDate);
        }

        jdbc.update("INSERT INTO backtest_quota_daily_usage(owner_id, usage_date, used_count) VALUES (?, ?, 0) "
                        + "ON CONFLICT (owner_id, usage_date) DO NOTHING", ownerId, usageDate);
        jdbc.query("SELECT used_count FROM backtest_quota_daily_usage WHERE owner_id = ? AND usage_date = ? FOR UPDATE",
                (rs, rowNum) -> rs.getInt("used_count"), ownerId, usageDate);
        int dailyUsed = jdbc.queryForObject("SELECT used_count FROM backtest_quota_daily_usage WHERE owner_id = ? AND usage_date = ?",
                Integer.class, ownerId, usageDate);
        if (maxDaily != null && dailyUsed >= maxDaily) {
            throw new EntitlementQuotaExceededException("maxDailyBacktests", maxDaily, dailyUsed);
        }
        int concurrentUsed = jdbc.queryForObject(
                "SELECT COUNT(*) FROM backtest_concurrency_leases WHERE owner_id = ? AND status = 'HELD'",
                Integer.class, ownerId);
        if (maxConcurrent != null && concurrentUsed >= maxConcurrent) {
            throw new EntitlementQuotaExceededException("maxConcurrentBacktests", maxConcurrent, concurrentUsed);
        }

        jdbc.update("INSERT INTO backtest_concurrency_leases(run_id, owner_id, usage_date, status, max_concurrent, max_daily) "
                        + "VALUES (?, ?, ?, 'HELD', ?, ?)", runId, ownerId, usageDate, maxConcurrent, maxDaily);
        jdbc.update("UPDATE backtest_quota_daily_usage SET used_count = used_count + 1, updated_at = CURRENT_TIMESTAMP "
                        + "WHERE owner_id = ? AND usage_date = ?", ownerId, usageDate);
        return new BacktestQuotaReservation(runId, usageDate,
                maxConcurrent == null ? null : maxConcurrent.intValue(),
                maxDaily == null ? null : maxDaily.intValue(), concurrentUsed + 1, dailyUsed + 1);
    }

    private BacktestQuotaReservation currentReservation(String runId, LocalDate leaseDate, Long maxConcurrent,
                                                         Long maxDaily, String ownerId, LocalDate usageDate) {
        int concurrentUsed = jdbc.queryForObject(
                "SELECT COUNT(*) FROM backtest_concurrency_leases WHERE owner_id = ? AND status = 'HELD'",
                Integer.class, ownerId);
        Integer dailyUsed = jdbc.queryForObject(
                "SELECT used_count FROM backtest_quota_daily_usage WHERE owner_id = ? AND usage_date = ?",
                Integer.class, ownerId, leaseDate == null ? usageDate : leaseDate);
        return new BacktestQuotaReservation(runId, leaseDate,
                maxConcurrent == null ? null : maxConcurrent.intValue(),
                maxDaily == null ? null : maxDaily.intValue(), concurrentUsed, dailyUsed == null ? 0 : dailyUsed);
    }

    @Override
    @Transactional
    public boolean release(String ownerId, String runId) {
        return jdbc.update("UPDATE backtest_concurrency_leases SET status = 'RELEASED', released_at = CURRENT_TIMESTAMP "
                + "WHERE run_id = ? AND owner_id = ? AND status = 'HELD'", runId, ownerId) == 1;
    }

    @Override
    @Transactional(readOnly = true)
    public BacktestQuotaUsage usage(String ownerId, LocalDate usageDate) {
        Integer daily = jdbc.query("SELECT used_count FROM backtest_quota_daily_usage WHERE owner_id = ? AND usage_date = ?",
                (rs, rowNum) -> rs.getInt("used_count"), ownerId, usageDate).stream().findFirst().orElse(0);
        Integer concurrent = jdbc.queryForObject(
                "SELECT COUNT(*) FROM backtest_concurrency_leases WHERE owner_id = ? AND status = 'HELD'",
                Integer.class, ownerId);
        return new BacktestQuotaUsage(ownerId, usageDate, concurrent == null ? 0 : concurrent, daily);
    }

    private record LeaseRow(LocalDate usageDate) { }
}
