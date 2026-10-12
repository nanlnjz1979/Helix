package com.helix.quant.simulator;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link SimulatorSessionRepository} 的 JDBC 实现（PostgreSQL）。
 *
 * <p>组合状态更新以 {@code portfolio_state_version} 作乐观锁条件；会话的多个 JSON 列以 jsonb 存储，
 * 读取时反序列化为 Map/List。</p>
 */
@Repository
public class JdbcSimulatorSessionRepository implements SimulatorSessionRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcSimulatorSessionRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public Optional<SimulatorSessionRecord> findById(String sessionId) {
        return jdbc.query("""
                SELECT id, owner_id, strategy_version_id, source_backtest_run_id, status, entry_point,
                       dataset_json, symbols_json, cost_model_json, risk_rule_set_json, strategy_code,
                       strategy_code_hash, initial_capital, start_date, asof_date, portfolio_state_json,
                       portfolio_state_version, qwesdk_version, agreement_version, created_at, updated_at,
                       source_strategy_name, source_date_range_start, source_date_range_end
                FROM simulator_sessions WHERE id = ?
                """, this::mapOne, sessionId).stream().findFirst();
    }

    // FOR UPDATE 行锁，需在事务内使用，用于串行化同一会话的推进
    @Override
    public Optional<SimulatorSessionRecord> findByIdForUpdate(String sessionId) {
        return jdbc.query("""
                SELECT id, owner_id, strategy_version_id, source_backtest_run_id, status, entry_point,
                       dataset_json, symbols_json, cost_model_json, risk_rule_set_json, strategy_code,
                       strategy_code_hash, initial_capital, start_date, asof_date, portfolio_state_json,
                       portfolio_state_version, qwesdk_version, agreement_version, created_at, updated_at,
                       source_strategy_name, source_date_range_start, source_date_range_end
                FROM simulator_sessions WHERE id = ? FOR UPDATE
                """, this::mapOne, sessionId).stream().findFirst();
    }

    @Override
    public Optional<SimulatorSessionRecord> findByIdForOwner(String sessionId, String ownerId) {
        return jdbc.query("""
                SELECT id, owner_id, strategy_version_id, source_backtest_run_id, status, entry_point,
                       dataset_json, symbols_json, cost_model_json, risk_rule_set_json, strategy_code,
                       strategy_code_hash, initial_capital, start_date, asof_date, portfolio_state_json,
                       portfolio_state_version, qwesdk_version, agreement_version, created_at, updated_at,
                       source_strategy_name, source_date_range_start, source_date_range_end
                FROM simulator_sessions WHERE id = ? AND owner_id = ?
                """, this::mapOne, sessionId, ownerId).stream().findFirst();
    }

    @Override
    public List<SimulatorSessionRecord> listByOwner(String ownerId, int limit) {
        return jdbc.query("""
                SELECT id, owner_id, strategy_version_id, source_backtest_run_id, status, entry_point,
                       dataset_json, symbols_json, cost_model_json, risk_rule_set_json, strategy_code,
                       strategy_code_hash, initial_capital, start_date, asof_date, portfolio_state_json,
                       portfolio_state_version, qwesdk_version, agreement_version, created_at, updated_at,
                       source_strategy_name, source_date_range_start, source_date_range_end
                FROM simulator_sessions WHERE owner_id = ?
                ORDER BY updated_at DESC
                LIMIT ?
                """, this::mapOne, ownerId, limit);
    }

    @Override
    public List<SimulatorSessionRecord> listByStatus(String status, int limit) {
        return jdbc.query("""
                SELECT id, owner_id, strategy_version_id, source_backtest_run_id, status, entry_point,
                       dataset_json, symbols_json, cost_model_json, risk_rule_set_json, strategy_code,
                       strategy_code_hash, initial_capital, start_date, asof_date, portfolio_state_json,
                       portfolio_state_version, qwesdk_version, agreement_version, created_at, updated_at,
                       source_strategy_name, source_date_range_start, source_date_range_end
                FROM simulator_sessions WHERE status = ?
                ORDER BY updated_at ASC
                LIMIT ?
                """, this::mapOne, status, limit);
    }

    @Override
    public List<String> listOwnerIds(int limit) {
        return jdbc.queryForList(
                "SELECT DISTINCT owner_id FROM simulator_sessions ORDER BY owner_id LIMIT ?",
                String.class, limit);
    }

    @Override
    public SimulatorSessionRecord insert(SimulatorSessionRecord session) {
        jdbc.update("""
                INSERT INTO simulator_sessions
                (id, owner_id, strategy_version_id, source_backtest_run_id, status, entry_point,
                 dataset_json, symbols_json, cost_model_json, risk_rule_set_json, strategy_code,
                 strategy_code_hash, initial_capital, start_date, asof_date, portfolio_state_json,
                 portfolio_state_version, qwesdk_version, agreement_version, created_at, updated_at,
                 source_strategy_name, source_date_range_start, source_date_range_end)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?::jsonb, ?, ?, ?, ?, ?, ?::jsonb,
                        ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                session.id(), session.ownerId(), session.strategyVersionId(), session.sourceBacktestRunId(),
                session.status(), session.entryPoint(), json(session.dataset()), json(session.symbols()),
                json(session.costModel()), json(session.riskRuleSet()), session.strategyCode(),
                session.strategyCodeHash(), session.initialCapital(), session.startDate(), session.asofDate(),
                json(session.portfolioState()), session.portfolioStateVersion(), session.qwesdkVersion(),
                session.agreementVersion(), session.createdAt(), session.updatedAt(), session.sourceStrategyName(),
                session.sourceDateRangeStart(), session.sourceDateRangeEnd());
        return session;
    }

    // 乐观锁：仅当库中版本等于 expectedVersion 时更新，返回是否命中（false 即版本冲突）
    @Override
    public boolean updatePortfolioState(String sessionId, long expectedVersion, Map<String, Object> portfolioState,
                                        LocalDate asofDate, long nextVersion) {
        int updated = jdbc.update("""
                UPDATE simulator_sessions
                SET portfolio_state_json = ?::jsonb,
                    portfolio_state_version = ?,
                    asof_date = ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND portfolio_state_version = ?
                """, json(portfolioState), nextVersion, asofDate, sessionId, expectedVersion);
        return updated == 1;
    }

    // 条件状态跃迁：仅当当前状态等于 fromStatus 时生效，避免并发下的重复或非法转换
    @Override
    public boolean updateStatus(String sessionId, String ownerId, String fromStatus, String toStatus) {
        int updated = jdbc.update("""
                UPDATE simulator_sessions
                SET status = ?, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND owner_id = ? AND status = ?
                """, toStatus, sessionId, ownerId, fromStatus);
        return updated == 1;
    }

    @Override
    public boolean updateStatus(String sessionId, String ownerId, String toStatus) {
        int updated = jdbc.update("""
                UPDATE simulator_sessions
                SET status = ?, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND owner_id = ?
                """, toStatus, sessionId, ownerId);
        return updated == 1;
    }

    // 删除前置校验：仍有推进或追赶任务在跑时不允许删，避免回调写回已删会话
    @Override
    public boolean hasInFlightWork(String sessionId) {
        Boolean inFlight = jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM simulator_day_advances
                              WHERE session_id = ? AND status IN ('QUEUED', 'RUNNING'))
                    OR EXISTS(SELECT 1 FROM simulator_catch_up_jobs
                              WHERE session_id = ? AND status IN ('QUEUED', 'RUNNING'))
                """, Boolean.class, sessionId, sessionId);
        return Boolean.TRUE.equals(inFlight);
    }

    // 子表先删再删会话本体；资金流水刻意保留，划拨/结算已经真实发生过
    @Override
    public boolean deleteByIdForOwner(String sessionId, String ownerId) {
        // 先确认归属，否则越权调用会连带删掉别人的从属数据
        Integer owned = jdbc.queryForObject(
                "SELECT COUNT(*) FROM simulator_sessions WHERE id = ? AND owner_id = ?",
                Integer.class, sessionId, ownerId);
        if (owned == null || owned == 0) {
            return false;
        }
        jdbc.update("DELETE FROM simulator_catch_up_jobs WHERE session_id = ?", sessionId);
        jdbc.update("DELETE FROM simulator_risk_events WHERE session_id = ?", sessionId);
        jdbc.update("DELETE FROM simulator_trades WHERE session_id = ?", sessionId);
        jdbc.update("DELETE FROM simulator_position_snapshots WHERE session_id = ?", sessionId);
        jdbc.update("DELETE FROM simulator_equity_curve WHERE session_id = ?", sessionId);
        jdbc.update("DELETE FROM simulator_day_advances WHERE session_id = ?", sessionId);
        jdbc.update("DELETE FROM simulator_sessions WHERE id = ? AND owner_id = ?", sessionId, ownerId);
        return true;
    }

    private SimulatorSessionRecord mapOne(ResultSet rs, int rowNum) throws SQLException {
        return new SimulatorSessionRecord(
                rs.getString("id"),
                rs.getString("owner_id"),
                rs.getString("strategy_version_id"),
                rs.getString("source_backtest_run_id"),
                rs.getString("status"),
                rs.getString("entry_point"),
                readMap(rs.getString("dataset_json")),
                readList(rs.getString("symbols_json")),
                readMap(rs.getString("cost_model_json")),
                readMap(rs.getString("risk_rule_set_json")),
                rs.getString("strategy_code"),
                rs.getString("strategy_code_hash"),
                rs.getBigDecimal("initial_capital"),
                rs.getObject("start_date", LocalDate.class),
                rs.getObject("asof_date", LocalDate.class),
                readMap(rs.getString("portfolio_state_json")),
                rs.getLong("portfolio_state_version"),
                rs.getString("qwesdk_version"),
                rs.getString("agreement_version"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class),
                rs.getString("source_strategy_name"),
                rs.getObject("source_date_range_start", LocalDate.class),
                rs.getObject("source_date_range_end", LocalDate.class));
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException exception) {
            throw new SimulatorValidationException("模拟会话 JSON 无法序列化");
        }
    }

    private Map<String, Object> readMap(String value) {
        try {
            return objectMapper.readValue(value == null ? "{}" : value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("模拟会话 JSON 损坏", exception);
        }
    }

    private List<String> readList(String value) {
        try {
            return objectMapper.readValue(value == null ? "[]" : value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("模拟会话 symbols JSON 损坏", exception);
        }
    }
}
