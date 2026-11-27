package com.helix.quant.simulator;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link SimulatorCatchUpJobRepository} 的 JDBC 实现（PostgreSQL）。
 *
 * <p>{@code claimNext} 用 CTE + {@code FOR UPDATE SKIP LOCKED} 挑选候选行并原子写入租约，
 * 使多实例可安全接管超时任务而不重复认领。</p>
 */
@Repository
public class JdbcSimulatorCatchUpJobRepository implements SimulatorCatchUpJobRepository {
    private static final String COLUMNS = "id, owner_id, session_id, status, planned_dates_json, requested_days, "
            + "completed_days, current_trade_date, current_advance_id, stop_reason, created_at, updated_at, "
            + "claim_token, claim_until";

    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcSimulatorCatchUpJobRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public SimulatorCatchUpJobRecord insert(SimulatorCatchUpJobRecord job) {
        jdbc.update("""
                INSERT INTO simulator_catch_up_jobs
                (id, owner_id, session_id, status, planned_dates_json, requested_days, completed_days,
                 current_trade_date, current_advance_id, stop_reason, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?, ?, ?)
                """, job.id(), job.ownerId(), job.sessionId(), job.status(), json(job.plannedDates()),
                job.plannedDates().size(), job.completedDays(), job.currentTradeDate(), job.currentAdvanceId(),
                job.stopReason(), job.createdAt(), job.updatedAt());
        return job;
    }

    @Override
    public Optional<SimulatorCatchUpJobRecord> findByIdForSession(String sessionId, String jobId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM simulator_catch_up_jobs WHERE session_id = ? AND id = ?",
                this::mapOne, sessionId, jobId).stream().findFirst();
    }

    @Override
    public Optional<SimulatorCatchUpJobRecord> findActiveBySession(String sessionId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM simulator_catch_up_jobs "
                        + "WHERE session_id = ? AND status IN ('QUEUED', 'RUNNING')",
                this::mapOne, sessionId).stream().findFirst();
    }

    @Override
    public Optional<SimulatorCatchUpJobRecord> claimNext(String claimToken, Duration lease) {
        // The lease plus SKIP LOCKED lets separate app instances recover abandoned work without double claims.
        return jdbc.query("""
                WITH candidate AS (
                    SELECT id FROM simulator_catch_up_jobs
                    WHERE status IN ('QUEUED', 'RUNNING')
                      AND (claim_until IS NULL OR claim_until < CURRENT_TIMESTAMP)
                    ORDER BY updated_at, created_at, id
                    FOR UPDATE SKIP LOCKED
                    LIMIT 1
                )
                UPDATE simulator_catch_up_jobs job
                SET status = 'RUNNING', claim_token = ?,
                    claim_until = CURRENT_TIMESTAMP + (? * INTERVAL '1 millisecond'),
                    updated_at = CURRENT_TIMESTAMP
                FROM candidate WHERE job.id = candidate.id
                RETURNING job.id AS id, job.owner_id AS owner_id, job.session_id AS session_id,
                          job.status AS status, job.planned_dates_json AS planned_dates_json,
                          job.requested_days AS requested_days, job.completed_days AS completed_days,
                          job.current_trade_date AS current_trade_date,
                          job.current_advance_id AS current_advance_id, job.stop_reason AS stop_reason,
                          job.created_at AS created_at, job.updated_at AS updated_at,
                          job.claim_token AS claim_token, job.claim_until AS claim_until
                """, this::mapOne, claimToken, lease.toMillis()).stream().findFirst();
    }

    // 仅任务持有者可关联推进；current_advance_id 允许为空或与本次相同，保证幂等重试
    @Override
    public boolean attachAdvance(String jobId, String claimToken, LocalDate tradeDate, String advanceId) {
        return jdbc.update("""
                UPDATE simulator_catch_up_jobs
                SET current_trade_date = ?, current_advance_id = ?, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = 'RUNNING' AND claim_token = ?
                  AND (current_advance_id IS NULL OR current_advance_id = ?)
                """, tradeDate, advanceId, jobId, claimToken, advanceId) == 1;
    }

    // 按会话最终状态与完成度决定任务去向：会话非 RUNNING→CANCELLED；已补满→SUCCEEDED；否则继续 RUNNING
    @Override
    public int completeAdvance(String advanceId, String sessionStatus) {
        return jdbc.update("""
                UPDATE simulator_catch_up_jobs
                SET completed_days = completed_days + 1,
                    status = CASE
                        WHEN ? <> 'RUNNING' THEN 'CANCELLED'
                        WHEN completed_days + 1 >= requested_days THEN 'SUCCEEDED'
                        ELSE 'RUNNING'
                    END,
                    stop_reason = CASE
                        WHEN ? <> 'RUNNING' THEN 'SESSION_' || ?
                        WHEN completed_days + 1 >= requested_days THEN 'COMPLETED'
                        ELSE NULL
                    END,
                    current_trade_date = NULL, current_advance_id = NULL,
                    claim_token = NULL, claim_until = NULL, updated_at = CURRENT_TIMESTAMP
                WHERE status = 'RUNNING' AND current_advance_id = ?
                """, sessionStatus, sessionStatus, sessionStatus, advanceId);
    }

    @Override
    public int failAdvance(String advanceId, String stopReason) {
        return jdbc.update("""
                UPDATE simulator_catch_up_jobs
                SET status = 'FAILED', stop_reason = ?, current_trade_date = NULL,
                    current_advance_id = NULL, claim_token = NULL, claim_until = NULL,
                    updated_at = CURRENT_TIMESTAMP
                WHERE status = 'RUNNING' AND current_advance_id = ?
                """, stopReason, advanceId);
    }

    /**
     * 跳过当前推进日：推进游标 +1，任务继续。
     *
     * <p>用于「该日无行情」（法定节假日）——计划日期按工作日排，不认节假日，遇到休市日
     * 应当跳过而不是让整个任务失败。跳过也计入 completed_days，因为计划里的这一天已经
     * 处理完（只是没有行情可跑）。</p>
     */
    @Override
    public int skipAdvance(String advanceId) {
        // 历史语义：曾用于「该日无行情（法定节假日）跳过该日继续」。自交易日历接入后，
        // 休市日不再进入推进计划，DATASET_NOT_READY 也不再被当作节假日兜底，因此生产调用链
        // 不再使用本方法；保留接口供历史兼容，不得在新逻辑中调用。
        return jdbc.update("""
                UPDATE simulator_catch_up_jobs
                SET completed_days = completed_days + 1,
                    status = CASE
                        WHEN completed_days + 1 >= requested_days THEN 'SUCCEEDED'
                        ELSE 'RUNNING'
                    END,
                    stop_reason = CASE
                        WHEN completed_days + 1 >= requested_days THEN 'COMPLETED'
                        ELSE NULL
                    END,
                    current_trade_date = NULL, current_advance_id = NULL,
                    claim_token = NULL, claim_until = NULL, updated_at = CURRENT_TIMESTAMP
                WHERE status = 'RUNNING' AND current_advance_id = ?
                """, advanceId);
    }

    @Override
    public int finish(String jobId, String claimToken, String status, String stopReason) {
        return jdbc.update("""
                UPDATE simulator_catch_up_jobs
                SET status = ?, stop_reason = ?, current_trade_date = NULL, current_advance_id = NULL,
                    claim_token = NULL, claim_until = NULL, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status IN ('QUEUED', 'RUNNING') AND claim_token = ?
                """, status, stopReason, jobId, claimToken);
    }

    @Override
    public void releaseClaim(String jobId, String claimToken) {
        jdbc.update("""
                UPDATE simulator_catch_up_jobs SET claim_token = NULL, claim_until = NULL
                WHERE id = ? AND status IN ('QUEUED', 'RUNNING') AND claim_token = ?
                """, jobId, claimToken);
    }

    @Override
    public boolean hasActiveJob(String sessionId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM simulator_catch_up_jobs
                WHERE session_id = ? AND status IN ('QUEUED', 'RUNNING')
                """, Integer.class, sessionId);
        return count != null && count > 0;
    }

    private SimulatorCatchUpJobRecord mapOne(ResultSet rs, int rowNum) throws SQLException {
        return new SimulatorCatchUpJobRecord(rs.getString("id"), rs.getString("owner_id"),
                rs.getString("session_id"), rs.getString("status"), readDates(rs.getString("planned_dates_json")),
                rs.getInt("completed_days"), rs.getObject("current_trade_date", LocalDate.class),
                rs.getString("current_advance_id"), rs.getString("stop_reason"),
                rs.getObject("created_at", OffsetDateTime.class), rs.getObject("updated_at", OffsetDateTime.class),
                rs.getString("claim_token"), rs.getObject("claim_until", OffsetDateTime.class));
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? List.of() : value);
        } catch (JsonProcessingException exception) {
            throw new SimulatorValidationException("模拟追赶计划无法序列化");
        }
    }

    private List<LocalDate> readDates(String value) {
        try {
            List<String> dates = objectMapper.readValue(value, new TypeReference<>() { });
            return dates.stream().map(LocalDate::parse).toList();
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("模拟追赶日期计划损坏", exception);
        }
    }
}
