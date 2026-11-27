package com.helix.quant.backtest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;

/**
 * {@link BacktestCatalogRepository} 的 JDBC 实现，读取策略版本/模板版本/数据集版本的目录元数据。
 * {@code findDatasetVersion} 只返回 {@code lifecycle_status='ready'} 的版本；
 * parameter_schema/manifest_json 等 JSON 列反序列化失败抛 IllegalStateException（视为数据损坏）。
 */
@Repository
public class JdbcBacktestCatalogRepository implements BacktestCatalogRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcBacktestCatalogRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public Optional<StrategyVersionRecord> findStrategyVersion(String strategyVersionId) {
        return jdbc.query(
                "SELECT sv.id, sv.strategy_id, s.owner_id AS strategy_owner_id, s.name AS strategy_name, "
                        + "(s.deleted_at IS NOT NULL) AS strategy_deleted, "
                        + "sv.version_no, sv.code_hash, "
                        + "sv.status, sv.parameter_schema, sv.template_version_id, sv.code, "
                        + "sv.execution_capabilities "
                        + "FROM strategy_versions sv JOIN strategies s ON s.id = sv.strategy_id WHERE sv.id = ?",
                this::mapStrategy, strategyVersionId).stream().findFirst();
    }

    @Override
    public Optional<TemplateVersionRecord> findTemplateVersion(String templateVersionId) {
        return jdbc.query(
                "SELECT id, template_id, version_no, status, language, sdk_type, minimum_sdk_version, "
                        + "risk_level, code_hash, parameter_schema FROM template_versions WHERE id = ?",
                this::mapTemplate, templateVersionId).stream().findFirst();
    }

    @Override
    public Optional<DatasetVersionRecord> findDatasetVersion(String datasetId, String version) {
        return jdbc.query(
                        "SELECT id, version, manifest_hash, adjustment_mode, coverage_start, coverage_end, quality_status, lifecycle_status, "
                        + "schema_version, manifest_json, component_coverage_json, latest_complete_trading_date, "
                        + "common_backtest_end, point_in_time_json, storage_mode, display_name "
                        + "FROM dataset_versions WHERE id = ? AND version = ? AND lifecycle_status = 'ready'",
                this::mapDataset, datasetId, version).stream().findFirst();
    }

    @Override
    public Optional<DatasetVersionRecord> findLatestReadyDataset(String datasetId) {
        return jdbc.query(
                        "SELECT id, version, manifest_hash, adjustment_mode, coverage_start, coverage_end, quality_status, lifecycle_status, "
                        + "schema_version, manifest_json, component_coverage_json, latest_complete_trading_date, "
                        + "common_backtest_end, point_in_time_json, storage_mode, display_name "
                        + "FROM dataset_versions WHERE id = ? AND lifecycle_status = 'ready' AND quality_status = 'ready' "
                        + "ORDER BY registered_at DESC NULLS LAST, updated_at DESC, version DESC LIMIT 1",
                this::mapDataset, datasetId).stream().findFirst();
    }

    private StrategyVersionRecord mapStrategy(ResultSet rs, int rowNum) throws SQLException {
        return new StrategyVersionRecord(rs.getString("id"), rs.getString("strategy_id"),
                rs.getString("strategy_owner_id"), rs.getInt("version_no"), rs.getString("code_hash"), rs.getString("status"),
                readSchema(rs.getString("parameter_schema")), rs.getString("template_version_id"),
                rs.getString("code"), rs.getString("strategy_name"), rs.getBoolean("strategy_deleted"),
                readJson(rs.getString("execution_capabilities")));
    }

    private TemplateVersionRecord mapTemplate(ResultSet rs, int rowNum) throws SQLException {
        return new TemplateVersionRecord(rs.getString("id"), rs.getString("template_id"),
                rs.getInt("version_no"), rs.getString("status"), rs.getString("language"),
                rs.getString("sdk_type"), rs.getString("minimum_sdk_version"), rs.getString("risk_level"),
                rs.getString("code_hash"), readSchema(rs.getString("parameter_schema")));
    }

    private DatasetVersionRecord mapDataset(ResultSet rs, int rowNum) throws SQLException {
        return new DatasetVersionRecord(rs.getString("id"), rs.getString("version"),
                rs.getString("manifest_hash"), rs.getString("adjustment_mode"),
                rs.getObject("coverage_start", java.time.LocalDate.class),
                rs.getObject("coverage_end", java.time.LocalDate.class), rs.getString("quality_status"),
                rs.getString("lifecycle_status"), rs.getString("schema_version"),
                readJson(rs.getString("manifest_json")), readJson(rs.getString("component_coverage_json")),
                rs.getObject("latest_complete_trading_date", java.time.LocalDate.class),
                rs.getObject("common_backtest_end", java.time.LocalDate.class), readJson(rs.getString("point_in_time_json")),
                rs.getString("storage_mode"), rs.getString("display_name"));
    }

    private Map<String, Object> readSchema(String value) {
        try {
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("策略参数 Schema 损坏", exception);
        }
    }

    private Map<String, Object> readJson(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("数据集 JSON 元数据损坏", exception);
        }
    }
}
