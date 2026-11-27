package com.helix.quant.simulator;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;

/**
 * {@link SimulatorDayAdvanceRepository} 的 JDBC 实现（PostgreSQL）。
 *
 * <p>状态流转用带条件的 UPDATE（如 {@code WHERE status = 'QUEUED'}）实现，天然避免并发下的非法跃迁；
 * request/result_summary 以 jsonb 存储，读取时反序列化。</p>
 */
@Repository
public class JdbcSimulatorDayAdvanceRepository implements SimulatorDayAdvanceRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcSimulatorDayAdvanceRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public Optional<SimulatorDayAdvanceRecord> findById(String advanceId) {
        return jdbc.query("""
                SELECT id, session_id, trade_date, status, idempotency_key, request_json, gateway_request_id,
                       celery_task_id, error_code, result_summary_json, portfolio_state_version_before,
                       portfolio_state_version_after, created_at, finished_at
                FROM simulator_day_advances WHERE id = ?
                """, this::mapOne, advanceId).stream().findFirst();
    }

    @Override
    public Optional<SimulatorDayAdvanceRecord> findByIdForSession(String sessionId, String advanceId) {
        return jdbc.query("""
                SELECT id, session_id, trade_date, status, idempotency_key, request_json, gateway_request_id,
                       celery_task_id, error_code, result_summary_json, portfolio_state_version_before,
                       portfolio_state_version_after, created_at, finished_at
                FROM simulator_day_advances WHERE id = ? AND session_id = ?
                """, this::mapOne, advanceId, sessionId).stream().findFirst();
    }

    @Override
    public Optional<SimulatorDayAdvanceRecord> findSucceeded(String sessionId, LocalDate tradeDate) {
        return findBySessionAndTradeDate(sessionId, tradeDate)
                .filter(record -> "SUCCEEDED".equalsIgnoreCase(record.status()));
    }

    @Override
    public Optional<SimulatorDayAdvanceRecord> findBySessionAndTradeDate(String sessionId, LocalDate tradeDate) {
        return jdbc.query("""
                SELECT id, session_id, trade_date, status, idempotency_key, request_json, gateway_request_id,
                       celery_task_id, error_code, result_summary_json, portfolio_state_version_before,
                       portfolio_state_version_after, created_at, finished_at
                FROM simulator_day_advances
                WHERE session_id = ? AND trade_date = ?
                ORDER BY created_at DESC
                LIMIT 1
                """, this::mapOne, sessionId, tradeDate).stream().findFirst();
    }

    @Override
    public Optional<SimulatorDayAdvanceRecord> findInFlight(String sessionId) {
        return jdbc.query("""
                SELECT id, session_id, trade_date, status, idempotency_key, request_json, gateway_request_id,
                       celery_task_id, error_code, result_summary_json, portfolio_state_version_before,
                       portfolio_state_version_after, created_at, finished_at
                FROM simulator_day_advances
                WHERE session_id = ? AND status IN ('QUEUED', 'RUNNING')
                ORDER BY created_at DESC
                LIMIT 1
                """, this::mapOne, sessionId).stream().findFirst();
    }

    @Override
    public java.util.List<SimulatorDayAdvanceRecord> listBySession(String sessionId, int offset, int limit) {
        return jdbc.query("""
                SELECT id, session_id, trade_date, status, idempotency_key, request_json, gateway_request_id,
                       celery_task_id, error_code, result_summary_json, portfolio_state_version_before,
                       portfolio_state_version_after, created_at, finished_at
                FROM simulator_day_advances
                WHERE session_id = ?
                ORDER BY trade_date DESC, created_at DESC, id DESC
                LIMIT ? OFFSET ?
                """, this::mapOne, sessionId, limit, offset);
    }

    @Override
    public SimulatorDayAdvanceRecord insert(SimulatorDayAdvanceRecord advance) {
        jdbc.update("""
                INSERT INTO simulator_day_advances
                (id, session_id, trade_date, status, idempotency_key, request_json, gateway_request_id,
                 celery_task_id, error_code, result_summary_json, portfolio_state_version_before,
                 portfolio_state_version_after, created_at, finished_at)
                VALUES (?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?::jsonb, ?, ?, ?, ?)
                """,
                advance.id(), advance.sessionId(), advance.tradeDate(), advance.status(),
                advance.idempotencyKey(), json(advance.request()), advance.gatewayRequestId(),
                advance.celeryTaskId(), advance.errorCode(), json(advance.resultSummary()),
                advance.portfolioStateVersionBefore(), advance.portfolioStateVersionAfter(),
                advance.createdAt(), advance.finishedAt());
        return advance;
    }

    // 仅 FAILED/CANCELLED 可重置；清空 Gateway 关联与完成信息，回到干净的 QUEUED 重试状态
    @Override
    public SimulatorDayAdvanceRecord requeueFailed(String advanceId, Map<String, Object> request,
                                                   String idempotencyKey, long portfolioStateVersionBefore) {
        jdbc.update("""
                UPDATE simulator_day_advances
                SET status = 'QUEUED',
                    error_code = NULL,
                    result_summary_json = '{}'::jsonb,
                    gateway_request_id = NULL,
                    celery_task_id = NULL,
                    request_json = ?::jsonb,
                    idempotency_key = ?,
                    portfolio_state_version_before = ?,
                    portfolio_state_version_after = NULL,
                    finished_at = NULL
                WHERE id = ? AND status IN ('FAILED', 'CANCELLED')
                """, json(request), idempotencyKey, portfolioStateVersionBefore, advanceId);
        return findById(advanceId).orElseThrow(() -> new SimulatorNotFoundException(advanceId));
    }

    @Override
    public void attachGateway(String advanceId, String gatewayRequestId, String celeryTaskId) {
        jdbc.update("""
                UPDATE simulator_day_advances
                SET gateway_request_id = ?, celery_task_id = ?
                WHERE id = ?
                """, gatewayRequestId, celeryTaskId, advanceId);
    }

    // 带 WHERE status='QUEUED' 的条件更新，保证并发下不会把终态推进误改为 RUNNING
    @Override
    public void markRunning(String advanceId) {
        jdbc.update("""
                UPDATE simulator_day_advances
                SET status = 'RUNNING'
                WHERE id = ? AND status = 'QUEUED'
                """, advanceId);
    }

    @Override
    public void markSucceeded(String advanceId, long versionAfter, Map<String, Object> resultSummary) {
        jdbc.update("""
                UPDATE simulator_day_advances
                SET status = 'SUCCEEDED',
                    error_code = NULL,
                    result_summary_json = ?::jsonb,
                    portfolio_state_version_after = ?,
                    finished_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """, json(resultSummary), versionAfter, advanceId);
    }

    @Override
    public void markFailed(String advanceId, String errorCode, Map<String, Object> resultSummary) {
        jdbc.update("""
                UPDATE simulator_day_advances
                SET status = 'FAILED',
                    error_code = ?,
                    result_summary_json = ?::jsonb,
                    finished_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """, errorCode, json(resultSummary), advanceId);
    }

    @Override
    public boolean alreadySucceeded(String advanceId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM simulator_day_advances WHERE id = ? AND status = 'SUCCEEDED'",
                Integer.class, advanceId);
        return count != null && count > 0;
    }

    private SimulatorDayAdvanceRecord mapOne(ResultSet rs, int rowNum) throws SQLException {
        Long versionAfter = rs.getObject("portfolio_state_version_after") == null
                ? null : rs.getLong("portfolio_state_version_after");
        return new SimulatorDayAdvanceRecord(
                rs.getString("id"),
                rs.getString("session_id"),
                rs.getObject("trade_date", LocalDate.class),
                rs.getString("status"),
                rs.getString("idempotency_key"),
                readMap(rs.getString("request_json")),
                rs.getString("gateway_request_id"),
                rs.getString("celery_task_id"),
                rs.getString("error_code"),
                readMap(rs.getString("result_summary_json")),
                rs.getLong("portfolio_state_version_before"),
                versionAfter,
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("finished_at", OffsetDateTime.class));
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException exception) {
            throw new SimulatorValidationException("模拟推进结果无法序列化");
        }
    }

    private Map<String, Object> readMap(String value) {
        if (value == null || value.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("模拟推进 JSON 损坏", exception);
        }
    }
}
