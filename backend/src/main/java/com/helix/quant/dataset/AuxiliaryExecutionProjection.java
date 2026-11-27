package com.helix.quant.dataset;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.admin.ManifestHashing;
import com.helix.quant.backtest.DatasetVersionRecord;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Builds the execution-safe projection for a non-primary dataset role.
 *
 * <p>The parent execution snapshot must not contain catalog-only Manifest fields. In
 * particular, a legacy auxiliary component cannot be repaired by adding a
 * {@code storageMode} string: a versioned base must be reconstructed from the immutable
 * catalog row so that its table cutoffs and projection hash are consistent.</p>
 */
public final class AuxiliaryExecutionProjection {
    private static final Pattern SAFE_CLICKHOUSE_IDENTIFIER =
            Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,127}$");
    private static final Pattern SOURCE_CUTOFF = Pattern.compile("^[0-9]+$");

    private AuxiliaryExecutionProjection() {
    }

    public static Map<String, Object> fromRecord(String role, DatasetVersionRecord dataset,
                                                 ObjectMapper mapper) {
        if (role == null || role.isBlank()) {
            throw new IllegalArgumentException("辅助数据集 role 不能为空");
        }
        if (dataset == null) {
            throw new IllegalArgumentException("辅助数据集版本不存在: " + role);
        }
        if (!"ready".equals(dataset.lifecycleStatus()) || !"ready".equals(dataset.qualityStatus())) {
            throw new IllegalArgumentException("辅助数据集生命周期或质量状态不允许执行: "
                    + dataset.id() + "/" + dataset.version());
        }
        if (dataset.coverageStart() == null || dataset.coverageEnd() == null) {
            throw new IllegalArgumentException("辅助数据集覆盖范围不能为空: "
                    + dataset.id() + "/" + dataset.version());
        }

        Map<String, Object> manifest = dataset.manifestJson();
        if (manifest == null || !"v2".equals(String.valueOf(manifest.get("schemaVersion")))
                || !"clickhouse".equals(String.valueOf(manifest.get("sourceType")))) {
            throw new IllegalArgumentException("辅助数据集必须为 v2 ClickHouse Manifest: "
                    + dataset.id() + "/" + dataset.version());
        }
        if (!dataset.id().equals(String.valueOf(manifest.get("datasetId")))
                || !dataset.version().equals(String.valueOf(manifest.get("releaseVersion")))) {
            throw new IllegalArgumentException("辅助数据集 Manifest 身份与目录不一致: "
                    + dataset.id() + "/" + dataset.version());
        }

        String table = auxiliaryTable(manifest, role);
        String storageMode = String.valueOf(manifest.get("storageMode"));
        Map<String, String> sourceCutoffs = null;
        if ("versioned_base".equals(storageMode)) {
            sourceCutoffs = sourceCutoffs(manifest.get("sourceCutoffs"), table);
        }

        Map<String, String> coverage = Map.of(
                "start", dataset.coverageStart().toString(),
                "end", dataset.coverageEnd().toString());
        Map<String, String> executionMappings = Map.of(role, table);
        boolean pointInTime = pointInTime(role, dataset.pointInTime());

        Map<String, Object> projection = new LinkedHashMap<>();
        projection.put("role", role);
        projection.put("id", dataset.id());
        projection.put("version", dataset.version());
        projection.put("manifestHash", dataset.manifestHash());
        projection.put("coverage", coverage);
        projection.put("qualityStatus", dataset.qualityStatus());
        projection.put("pointInTime", pointInTime);
        projection.put("executionMappings", executionMappings);
        if (sourceCutoffs != null) {
            projection.put("storageMode", "versioned_base");
            projection.put("sourceCutoffs", sourceCutoffs);
        }
        projection.put("projectionHash", ManifestHashing.sha256Excluding(
                projection, "projectionHash", mapper));
        return projection;
    }

    private static String auxiliaryTable(Map<String, Object> manifest, String role) {
        Object mappingsValue = manifest.get("executionMappings");
        Object auxiliaryValue = mappingsValue instanceof Map<?, ?> mappings
                ? mappings.get("auxiliary") : null;
        Object tableValue = auxiliaryValue instanceof Map<?, ?> auxiliary
                ? auxiliary.get(role) : null;
        if (!(tableValue instanceof String table)
                || !SAFE_CLICKHOUSE_IDENTIFIER.matcher(table).matches()) {
            throw new IllegalArgumentException("辅助数据集缺少角色 " + role + " 的固定执行表映射");
        }
        return table;
    }

    private static Map<String, String> sourceCutoffs(Object value, String mappedTable) {
        if (!(value instanceof Map<?, ?> cutoffs) || cutoffs.isEmpty()) {
            throw new IllegalArgumentException("辅助基表数据集缺少 sourceCutoffs");
        }
        Map<String, String> validated = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : cutoffs.entrySet()) {
            if (!(entry.getKey() instanceof String sourceTable)
                    || !SAFE_CLICKHOUSE_IDENTIFIER.matcher(sourceTable).matches()
                    || !(entry.getValue() instanceof String cutoff)
                    || !SOURCE_CUTOFF.matcher(cutoff).matches()) {
                throw new IllegalArgumentException("辅助基表数据集 sourceCutoffs 格式不合法");
            }
            validated.put(sourceTable, cutoff);
        }
        if (mappedTable.startsWith("qv_")) {
            throw new IllegalArgumentException("辅助基表数据集不得引用 qv_ 视图");
        }
        if (!validated.containsKey(mappedTable)) {
            throw new IllegalArgumentException(
                    "辅助基表数据集 executionMappings 表未包含在 sourceCutoffs: " + mappedTable);
        }
        return Map.copyOf(validated);
    }

    private static boolean pointInTime(String role, Map<String, Object> pointInTime) {
        String key = switch (role) {
            case "financialMetrics" -> "financials";
            case "industryCongestion" -> "industryCongestion";
            default -> "indexConstituents";
        };
        return pointInTime != null && Boolean.TRUE.equals(pointInTime.get(key));
    }
}
