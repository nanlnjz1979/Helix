package com.helix.quant.admin;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 数据分析聚合的 JDBC 实现。
 *
 * <p>只做 GROUP BY 聚合，不在这里铺平空日；任一查询失败（DataAccessException）统一转
 * {@link AdminAnalyticsUnavailableException}。日边界用 {@code AT TIME ZONE 'UTC'} 固定，
 * 不依赖数据库会话时区。</p>
 */
@Repository
public class JdbcAdminAnalyticsRepository implements AdminAnalyticsRepository {
    /** 失败/超时回测没有 error_code 时的归并标签。 */
    static final String UNKNOWN_REASON = "UNKNOWN";

    private static final String BACKTEST = "backtest";
    private static final String FACTOR_RESEARCH = "factor_research";
    private static final String SIMULATOR = "simulator";

    private final JdbcOperations jdbc;

    public JdbcAdminAnalyticsRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Aggregates load(LocalDate from, LocalDate to) {
        OffsetDateTime start = atUtc(from);
        OffsetDateTime end = atUtc(to.plusDays(1));   // 上界取次日零点，左闭右开
        try {
            Map<LocalDate, AdminAnalytics.Runs.Day> runDays = runDays(start, end);
            Map<LocalDate, Long> newUsers = newUsers(start, end);
            Map<LocalDate, Long> activeUsers = activeUsers(start, end);
            long newUsersInRange = newUsers.values().stream().mapToLong(Long::longValue).sum();
            return new Aggregates(
                    runDays,
                    newUsers,
                    activeUsers,
                    durationDays(start, end),
                    count("SELECT COUNT(*) FROM users"),
                    newUsersInRange,
                    featureUsage(start, end),
                    failureReasons(start, end));
        } catch (DataAccessException exception) {
            throw new AdminAnalyticsUnavailableException(exception);
        }
    }

    /** 回测提交量与各终态数量，按 UTC 日分组；同一天的多个状态折叠成一条。 */
    private Map<LocalDate, AdminAnalytics.Runs.Day> runDays(OffsetDateTime start, OffsetDateTime end) {
        // 累计数组：[0]=total, [1]=succeeded, [2]=failed, [3]=timedOut
        Map<LocalDate, long[]> accumulator = new TreeMap<>();
        jdbc.query("SELECT (created_at AT TIME ZONE 'UTC')::date AS day, status, COUNT(*) AS count "
                        + "FROM backtest_runs WHERE created_at >= ? AND created_at < ? "
                        + "GROUP BY day, status",
                rs -> {
                    LocalDate day = rs.getObject("day", LocalDate.class);
                    long[] bucket = accumulator.computeIfAbsent(day, key -> new long[4]);
                    long value = rs.getLong("count");
                    bucket[0] += value;
                    switch (rs.getString("status")) {
                        case "succeeded" -> bucket[1] += value;
                        case "failed" -> bucket[2] += value;
                        case "timed_out" -> bucket[3] += value;
                        default -> { /* 在途状态只计入 total */ }
                    }
                }, start, end);
        Map<LocalDate, AdminAnalytics.Runs.Day> result = new LinkedHashMap<>();
        accumulator.forEach((day, bucket) -> result.put(day,
                new AdminAnalytics.Runs.Day(day, bucket[0], bucket[1], bucket[2], bucket[3])));
        return result;
    }

    /** 按 UTC 日的新增用户数。 */
    private Map<LocalDate, Long> newUsers(OffsetDateTime start, OffsetDateTime end) {
        return dailyCounts("SELECT (created_at AT TIME ZONE 'UTC')::date AS day, COUNT(*) AS count "
                + "FROM users WHERE created_at >= ? AND created_at < ? GROUP BY day", start, end);
    }

    /** 按 UTC 日的活跃用户数：当日提交过回测的去重 owner。 */
    private Map<LocalDate, Long> activeUsers(OffsetDateTime start, OffsetDateTime end) {
        return dailyCounts("SELECT (created_at AT TIME ZONE 'UTC')::date AS day, COUNT(DISTINCT owner_id) AS count "
                + "FROM backtest_runs WHERE created_at >= ? AND created_at < ? GROUP BY day", start, end);
    }

    /** 执行耗时来自资源用量表、排队时长来自回测提交，两者按天合并；缺哪半边补 null。 */
    private Map<LocalDate, AdminAnalytics.Duration.Day> durationDays(OffsetDateTime start, OffsetDateTime end) {
        Map<LocalDate, Double> averageMs = new TreeMap<>();
        Map<LocalDate, Double> p95Ms = new TreeMap<>();
        Map<LocalDate, Double> averageQueueMs = new TreeMap<>();

        jdbc.query("SELECT (recorded_at AT TIME ZONE 'UTC')::date AS day, "
                        + "AVG(duration_ms) AS avg_ms, "
                        + "percentile_cont(0.95) WITHIN GROUP (ORDER BY duration_ms) AS p95_ms "
                        + "FROM backtest_resource_usage WHERE recorded_at >= ? AND recorded_at < ? GROUP BY day",
                rs -> {
                    LocalDate day = rs.getObject("day", LocalDate.class);
                    Double avg = nullableDouble(rs, "avg_ms");
                    Double p95 = nullableDouble(rs, "p95_ms");
                    if (avg != null) averageMs.put(day, avg);
                    if (p95 != null) p95Ms.put(day, p95);
                }, start, end);

        jdbc.query("SELECT (created_at AT TIME ZONE 'UTC')::date AS day, "
                        + "AVG(EXTRACT(EPOCH FROM (queued_at - created_at)) * 1000) AS avg_queue_ms "
                        + "FROM backtest_runs WHERE created_at >= ? AND created_at < ? AND queued_at IS NOT NULL "
                        + "GROUP BY day",
                rs -> {
                    LocalDate day = rs.getObject("day", LocalDate.class);
                    Double queue = nullableDouble(rs, "avg_queue_ms");
                    if (queue != null) averageQueueMs.put(day, queue);
                }, start, end);

        // 三张表各自覆盖的天数不一定相同，取并集后按日期升序铺开；缺的字段保持 null
        Set<LocalDate> days = new TreeSet<>();
        days.addAll(averageMs.keySet());
        days.addAll(p95Ms.keySet());
        days.addAll(averageQueueMs.keySet());
        Map<LocalDate, AdminAnalytics.Duration.Day> result = new LinkedHashMap<>();
        for (LocalDate day : days) {
            result.put(day, new AdminAnalytics.Duration.Day(
                    day, averageMs.get(day), p95Ms.get(day), averageQueueMs.get(day)));
        }
        return result;
    }

    /** 窗口内各功能的提交次数，按次数倒序（并列按功能键升序）。 */
    private List<AdminAnalytics.FeatureUsage> featureUsage(OffsetDateTime start, OffsetDateTime end) {
        List<AdminAnalytics.FeatureUsage> rows = jdbc.query(
                "SELECT feature, COUNT(*) AS count FROM ("
                        + "SELECT '" + BACKTEST + "' AS feature FROM backtest_runs WHERE created_at >= ? AND created_at < ? "
                        + "UNION ALL SELECT '" + FACTOR_RESEARCH + "' FROM factor_research_runs WHERE created_at >= ? AND created_at < ? "
                        + "UNION ALL SELECT '" + SIMULATOR + "' FROM simulator_sessions WHERE created_at >= ? AND created_at < ?"
                        + ") t GROUP BY feature ORDER BY count DESC, feature",
                (rs, row) -> new AdminAnalytics.FeatureUsage(rs.getString("feature"), rs.getLong("count")),
                start, end, start, end, start, end);
        return rows == null ? List.of() : rows;
    }

    /** 窗口内失败/超时回测的错误码分布，按次数倒序；缺失错误码归为 UNKNOWN。 */
    private List<AdminAnalytics.FailureReason> failureReasons(OffsetDateTime start, OffsetDateTime end) {
        List<AdminAnalytics.FailureReason> rows = jdbc.query(
                "SELECT COALESCE(NULLIF(btrim(error_code), ''), '" + UNKNOWN_REASON + "') AS reason, COUNT(*) AS count "
                        + "FROM backtest_runs WHERE created_at >= ? AND created_at < ? "
                        + "AND status IN ('failed','timed_out') GROUP BY reason ORDER BY count DESC, reason",
                (rs, row) -> new AdminAnalytics.FailureReason(rs.getString("reason"), rs.getLong("count")),
                start, end);
        return rows == null ? List.of() : rows;
    }

    /** 通用的「按 UTC 日分组计数」查询。 */
    private Map<LocalDate, Long> dailyCounts(String sql, OffsetDateTime start, OffsetDateTime end) {
        Map<LocalDate, Long> result = new TreeMap<>();
        jdbc.query(sql, rs -> {
            result.put(rs.getObject("day", LocalDate.class), rs.getLong("count"));
        }, start, end);
        return result;
    }

    /** 单值计数查询；null 按 0 处理。 */
    private long count(String sql) {
        Number value = jdbc.queryForObject(sql, Number.class);
        return value == null ? 0L : value.longValue();
    }

    /** 取可空 double：SQL 的 AVG/percentile 在无样本时不会出现在分组里，但列本身可能为 null。 */
    private static Double nullableDouble(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    private static OffsetDateTime atUtc(LocalDate date) {
        return date.atStartOfDay().atOffset(ZoneOffset.UTC);
    }
}
