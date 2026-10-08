package com.helix.quant.backtest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;

/**
 * {@link BacktestResultRepository} 的 JDBC 实现，操作 {@code backtest_results} 表。
 * {@code insertIfAbsent} 以 run 唯一键幂等：重复回传返回 false；JSON 列（summary/series/warnings/runtime）
 * 以 jsonb 写入，反序列化失败抛 IllegalStateException。
 */
@Repository
public class JdbcBacktestResultRepository implements BacktestResultRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcBacktestResultRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean insertIfAbsent(BacktestResult result) {
        try {
            jdbc.update("INSERT INTO backtest_results(result_id, run_id, celery_task_id, schema_version, status, generated_at, "
                            + "summary_json, series_json, warnings_json, runtime_json, payload_sha256) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?::jsonb, ?)",
                    result.resultId(), result.runId(), result.celeryTaskId(), result.schemaVersion(), result.status(), result.generatedAt(),
                    json(result.summary()), json(result.series()), json(result.warnings()), json(result.runtime()),
                    result.payloadSha256());
            return true;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }

    @Override
    public Optional<BacktestResult> findByRunId(String runId) {
        return jdbc.query("SELECT result_id, run_id, celery_task_id, schema_version, status, generated_at, summary_json, series_json, "
                        + "warnings_json, runtime_json, payload_sha256 FROM backtest_results WHERE run_id = ?",
                this::mapOne, runId).stream().findFirst();
    }

    private BacktestResult mapOne(ResultSet rs, int rowNum) throws SQLException {
        return new BacktestResult(rs.getString("result_id"), rs.getString("run_id"), rs.getString("celery_task_id"), rs.getString("schema_version"),
                rs.getString("status"), rs.getObject("generated_at", OffsetDateTime.class),
                read(rs.getString("summary_json")), read(rs.getString("series_json")),
                read(rs.getString("warnings_json")), read(rs.getString("runtime_json")), rs.getString("payload_sha256"));
    }

    private String json(Map<String, Object> value) {
        try { return objectMapper.writeValueAsString(value == null ? Map.of() : value); }
        catch (JsonProcessingException exception) { throw new BacktestValidationException("回测结果无法序列化"); }
    }

    private Map<String, Object> read(String value) {
        try { return objectMapper.readValue(value, new TypeReference<>() { }); }
        catch (JsonProcessingException exception) { throw new IllegalStateException("回测结果 JSON 损坏", exception); }
    }
}
