package com.helix.quant.backtest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.entitlement.DatasetAuthorizationChecker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * {@link DatasetCatalogService} 的 JDBC 实现。
 *
 * <p>{@code listReady} 只返回 lifecycle/quality 均 ready、且 Manifest 合规（sourceType=clickhouse、
 * coverage 与列一致、daily.tables 含 none/qfq/hfq 且为合法标识符）的数据集版本，并按用户可见性过滤；
 * {@code getQuality} 查单版本质量摘要，版本不存在抛 DatasetNotFoundException，无权限抛授权拒绝异常。
 */
@Service
public class JdbcDatasetCatalogService implements DatasetCatalogService {
    private final JdbcOperations jdbc;
    private final DatasetAuthorizationChecker authorizations;
    private final ObjectMapper objectMapper;

    @Autowired
    public JdbcDatasetCatalogService(JdbcOperations jdbc, DatasetAuthorizationChecker authorizations) {
        this(jdbc, authorizations, new ObjectMapper());
    }

    public JdbcDatasetCatalogService(JdbcOperations jdbc, DatasetAuthorizationChecker authorizations,
                                     ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.authorizations = authorizations;
        this.objectMapper = objectMapper;
    }

    public JdbcDatasetCatalogService(JdbcOperations jdbc) {
        this(jdbc, null);
    }

    @Override
    public DatasetVersionPage listReady(String userId) {
        List<DatasetVersionSummary> items = jdbc.query(
                "SELECT id, version, manifest_hash, adjustment_mode, coverage_start, coverage_end, quality_status, "
                        + "schema_version, component_coverage_json, latest_complete_trading_date, common_backtest_end, "
                        + "point_in_time_json, storage_mode, display_name, manifest_json->>'market' AS market, manifest_json "
                        + "FROM dataset_versions WHERE lifecycle_status = 'ready' AND quality_status = 'ready' "
                        + "AND manifest_json IS NOT NULL AND manifest_json->>'sourceType' = 'clickhouse' "
                        + "AND jsonb_typeof(manifest_json #> '{coverage}') = 'object' "
                        + "AND COALESCE(manifest_json #>> '{coverage,start}', '') = coverage_start::text "
                        + "AND COALESCE(manifest_json #>> '{coverage,end}', '') = coverage_end::text "
                        + "AND (COALESCE(manifest_json->>'schemaVersion', 'v1') = 'v1' "
                        + "OR (manifest_json->>'schemaVersion' = 'v2' "
                        + "AND manifest_json #>> '{capabilities,backtestDailyExecution}' = 'true' "
                        + "AND manifest_json #>> '{capabilities,catalogOnly}' = 'false')) "
                        + "AND COALESCE(manifest_json #>> '{components,daily,database}', 'default') = 'default' "
                        + "AND jsonb_typeof(manifest_json #> '{components,daily,tables}') = 'object' "
                        + "AND COALESCE(manifest_json #>> '{components,daily,tables,none}', '') ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$' "
                        + "AND COALESCE(manifest_json #>> '{components,daily,tables,qfq}', '') ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$' "
                        + "AND COALESCE(manifest_json #>> '{components,daily,tables,hfq}', '') ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$' "
                        + "ORDER BY created_at DESC, id, version",
                (rs, rowNum) -> new DatasetVersionSummary(
                        rs.getString("id"), rs.getString("version"), rs.getString("manifest_hash"),
                        rs.getString("adjustment_mode"),
                        readAdjustmentModes(rs.getString("manifest_json"), rs.getString("adjustment_mode")),
                        rs.getObject("coverage_start", java.time.LocalDate.class),
                        rs.getObject("coverage_end", java.time.LocalDate.class), rs.getString("quality_status"),
                        rs.getString("schema_version"), readJson(rs.getString("component_coverage_json")),
                        rs.getObject("latest_complete_trading_date", java.time.LocalDate.class),
                        rs.getObject("common_backtest_end", java.time.LocalDate.class),
                        readJson(rs.getString("point_in_time_json")), rs.getString("storage_mode"),
                        rs.getString("display_name"), rs.getString("market")))
                .stream()
                .filter(item -> authorizations == null
                        || authorizations.hasAccess(userId, item.id(), item.version()))
                .toList();
        return new DatasetVersionPage(items);
    }

    @Override
    public DatasetQualitySummary getQuality(String userId, String datasetId, String version) {
        List<DatasetQualitySummary> items = jdbc.query(
                "SELECT id, version, quality_status, manifest_hash, coverage_start, coverage_end, adjustment_mode, "
                        + "schema_version, component_coverage_json, latest_complete_trading_date, common_backtest_end, point_in_time_json "
                        + "FROM dataset_versions WHERE id = ? AND version = ?",
                (rs, row) -> new DatasetQualitySummary(
                        rs.getString("id"), rs.getString("version"), rs.getString("quality_status"),
                        rs.getString("manifest_hash"), rs.getObject("coverage_start", java.time.LocalDate.class),
                        rs.getObject("coverage_end", java.time.LocalDate.class), rs.getString("adjustment_mode"),
                        List.<Map<String, Object>>of(), rs.getString("schema_version"),
                        readJson(rs.getString("component_coverage_json")),
                        rs.getObject("latest_complete_trading_date", java.time.LocalDate.class),
                        rs.getObject("common_backtest_end", java.time.LocalDate.class),
                        readJson(rs.getString("point_in_time_json"))), datasetId, version);
        if (items.isEmpty()) throw new DatasetNotFoundException(datasetId + ":" + version);
        if (authorizations != null && !authorizations.hasAccess(userId, datasetId, version)) {
            throw new com.helix.quant.entitlement.DatasetAuthorizationDeniedException(datasetId, version);
        }
        return items.get(0);
    }

    private List<String> readAdjustmentModes(String manifestJson, String fallback) {
        Map<String, Object> manifest = readJson(manifestJson);
        Object declared = manifest == null ? null : manifest.get("adjustmentModes");
        if (declared instanceof List<?> values) {
            List<String> modes = values.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .distinct()
                    .toList();
            if (!modes.isEmpty()) return modes;
        }
        return fallback == null || fallback.isBlank() ? List.of() : List.of(fallback);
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
