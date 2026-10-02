package com.helix.quant.strategy;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Repository
public class JdbcStrategyRepository implements StrategyRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcStrategyRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public StrategyPage findByOwner(String ownerId, int pageSize) {
        // Keep the card metrics and result link tied to the same persisted successful run.
        List<StrategySummary> rows = jdbc.query(
                "SELECT s.id, s.name, s.description, s.status, s.current_version_id, s.strategy_type, s.updated_at, "
                        + "latest.last_total_return, latest.last_max_drawdown, latest.last_annualized_return, "
                        + "latest.last_successful_run_id, latest.last_backtest_at "
                        + "FROM strategies s LEFT JOIN LATERAL ("
                        + "SELECT (res.summary_json ->> 'totalReturn')::double precision AS last_total_return, "
                        + "(res.summary_json ->> 'maxDrawdown')::double precision AS last_max_drawdown, "
                        + "(res.summary_json ->> 'annualizedReturn')::double precision AS last_annualized_return, "
                        + "r.run_id AS last_successful_run_id, "
                        + "r.created_at AS last_backtest_at "
                        + "FROM backtest_runs r "
                        + "JOIN strategy_versions v ON v.id = r.strategy_version_id "
                        + "JOIN backtest_results res ON res.run_id = r.run_id AND res.status = 'succeeded' "
                        + "WHERE v.strategy_id = s.id AND r.owner_id = s.owner_id AND r.status = 'succeeded' "
                        + "ORDER BY r.created_at DESC LIMIT 1"
                        + ") latest ON true "
                        + "WHERE s.owner_id = ? AND s.deleted_at IS NULL "
                        + "ORDER BY s.updated_at DESC, s.id DESC LIMIT ?",
                (rs, rowNum) -> new StrategySummary(
                        rs.getString("id"), rs.getString("name"), rs.getString("description"), rs.getString("status"),
                        rs.getString("current_version_id"), rs.getString("strategy_type"),
                        rs.getObject("updated_at", OffsetDateTime.class),
                        nullableDouble(rs, "last_total_return"),
                        nullableDouble(rs, "last_max_drawdown"),
                        nullableDouble(rs, "last_annualized_return"),
                        rs.getString("last_successful_run_id"),
                        rs.getObject("last_backtest_at", OffsetDateTime.class)),
                ownerId, pageSize);
        return new StrategyPage(rows, new PageInfo(null, false, pageSize, rows.size()));
    }

    @Override
    public StrategyDetail findDetailByOwner(String ownerId, String strategyId) {
        return jdbc.queryForObject(
                "SELECT s.id, s.name, s.description, s.strategy_type, s.status, "
                        + "v.id AS version_id, v.version_no, v.code, v.parameter_schema, v.code_hash, s.updated_at "
                        + "FROM strategies s JOIN strategy_versions v ON v.id = s.current_version_id "
                        + "WHERE s.id = ? AND s.owner_id = ? AND s.deleted_at IS NULL",
                (rs, rowNum) -> new StrategyDetail(
                        rs.getString("id"), rs.getString("name"), rs.getString("description"),
                        rs.getString("strategy_type"), rs.getString("version_id"), rs.getInt("version_no"),
                        rs.getString("code"), parametersMap(rs.getString("parameter_schema")),
                        rs.getString("code_hash"), rs.getString("status"),
                        rs.getObject("updated_at", OffsetDateTime.class)), strategyId, ownerId);
    }

    @Override
    @Transactional
    public StrategyCreated create(String ownerId, CreateStrategyRequest request, String codeHash) {
        String strategyId = "st_" + UUID.randomUUID().toString().replace("-", "");
        String versionId = "sv_" + UUID.randomUUID().toString().replace("-", "");
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbc.update("INSERT INTO strategies "
                        + "(id, owner_id, name, description, strategy_type, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, 'draft', ?, ?)",
                strategyId, ownerId, request.name(), request.description() == null ? "" : request.description(),
                request.strategyType(), now, now);
        jdbc.update("INSERT INTO strategy_versions "
                        + "(id, strategy_id, version_no, code, code_hash, status, parameter_schema, created_at) "
                        + "VALUES (?, ?, 1, ?, ?, 'draft', CAST(? AS jsonb), ?)",
                versionId, strategyId, request.code(), codeHash, parametersJson(request.parameters()), now);
        jdbc.update("UPDATE strategies SET current_version_id = ?, updated_at = ? WHERE id = ?",
                versionId, now, strategyId);
        return new StrategyCreated(strategyId, request.name(), request.strategyType(), "draft", versionId, 1,
                codeHash, now);
    }

    @Override
    @Transactional
    public StrategyCreated createFromTemplate(String ownerId, CreateStrategyRequest request, String templateVersionId,
                                               String codeHash) {
        String strategyId = "st_" + UUID.randomUUID().toString().replace("-", "");
        String versionId = "sv_" + UUID.randomUUID().toString().replace("-", "");
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbc.update("INSERT INTO strategies "
                        + "(id, owner_id, name, description, strategy_type, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, 'draft', ?, ?)",
                strategyId, ownerId, request.name(), request.description() == null ? "" : request.description(),
                request.strategyType(), now, now);
        jdbc.update("INSERT INTO strategy_versions "
                        + "(id, strategy_id, version_no, code, code_hash, status, parameter_schema, "
                        + "template_version_id, created_at) "
                        + "VALUES (?, ?, 1, ?, ?, 'draft', CAST(? AS jsonb), ?, ?)",
                versionId, strategyId, request.code(), codeHash, parametersJson(request.parameters()), templateVersionId, now);
        jdbc.update("UPDATE strategies SET current_version_id = ?, updated_at = ? WHERE id = ?",
                versionId, now, strategyId);
        return new StrategyCreated(strategyId, request.name(), request.strategyType(), "draft", versionId, 1,
                codeHash, now);
    }

    @Override
    public StrategyVersionPage findVersionsByOwner(String ownerId, String strategyId) {
        List<StrategyVersionSummary> rows = jdbc.query(
                "SELECT v.id, v.version_no, v.status, v.code_hash, v.template_version_id, v.created_at "
                        + "FROM strategy_versions v JOIN strategies s ON s.id = v.strategy_id "
                        + "WHERE v.strategy_id = ? AND s.owner_id = ? AND s.deleted_at IS NULL "
                        + "ORDER BY v.version_no DESC",
                (rs, rowNum) -> new StrategyVersionSummary(
                        rs.getString("id"), rs.getInt("version_no"), rs.getString("status"),
                        rs.getString("code_hash"), rs.getString("template_version_id"),
                        rs.getObject("created_at", OffsetDateTime.class)), strategyId, ownerId);
        return new StrategyVersionPage(rows);
    }

    @Override
    @Transactional
    public StrategyUpdated update(String ownerId, String strategyId, UpdateStrategyRequest request, String codeHash) {
        String versionId = "sv_" + UUID.randomUUID().toString().replace("-", "");
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Integer owned = jdbc.queryForObject(
                "SELECT COUNT(*) FROM strategies WHERE id = ? AND owner_id = ? AND deleted_at IS NULL",
                Integer.class, strategyId, ownerId);
        if (owned == null || owned == 0) {
            throw new StrategyNotFoundException(strategyId);
        }
        jdbc.queryForObject("SELECT id FROM strategies WHERE id = ? FOR UPDATE", String.class, strategyId);
        Integer nextVersion = jdbc.queryForObject(
                "SELECT COALESCE(MAX(version_no), 0) + 1 FROM strategy_versions WHERE strategy_id = ?",
                Integer.class, strategyId);
        if (nextVersion == null || nextVersion < 1) {
            throw new StrategyValidationException("策略版本号计算失败");
        }
        jdbc.update("INSERT INTO strategy_versions "
                        + "(id, strategy_id, version_no, code, code_hash, status, parameter_schema, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, 'draft', CAST(? AS jsonb), ?)",
                versionId, strategyId, nextVersion, request.code(), codeHash, parametersJson(request.parameters()), now);
        int updated = jdbc.update("UPDATE strategies SET name = ?, description = ?, strategy_type = ?, "
                        + "current_version_id = ?, updated_at = ? WHERE id = ? AND owner_id = ? AND deleted_at IS NULL",
                request.name(), request.description() == null ? "" : request.description(), request.strategyType(),
                versionId, now, strategyId, ownerId);
        if (updated == 0) {
            throw new StrategyNotFoundException(strategyId);
        }
        return new StrategyUpdated(strategyId, request.name(), request.strategyType(), "draft", versionId, nextVersion,
                codeHash, now);
    }

    private static Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    private String parametersJson(java.util.Map<String, Object> parameters) {
        try {
            return objectMapper.writeValueAsString(parameters == null ? java.util.Map.of() : parameters);
        } catch (JsonProcessingException exception) {
            throw new StrategyValidationException("策略参数格式不合法");
        }
    }

    private java.util.Map<String, Object> parametersMap(String json) {
        try {
            if (json == null || json.isBlank()) return java.util.Map.of();
            return objectMapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<java.util.Map<String, Object>>() {});
        } catch (JsonProcessingException exception) {
            throw new StrategyValidationException("策略参数格式不合法");
        }
    }
}
