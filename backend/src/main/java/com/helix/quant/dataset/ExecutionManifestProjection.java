package com.helix.quant.dataset;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.admin.ManifestHashing;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Produces the only dataset Manifest shape that may cross the execution boundary.
 *
 * <p>Full v2 Manifests contain audit-only DDL, row counts and structure catalogs.
 * QWeSDK deliberately rejects that shape so internal database details cannot leak
 * into a strategy process. The execution projection retains only the fields needed
 * to locate and interpret the daily tables, and binds itself to the immutable full
 * Manifest through {@code sourceManifestHash}.</p>
 */
public final class ExecutionManifestProjection {
    public static final String VERSIONED_VIEW_PROJECTION_VERSION = "1";
    public static final String VERSIONED_BASE_PROJECTION_VERSION = "2";

    private static final List<String> EXECUTION_FIELDS = List.of(
            "datasetId", "releaseVersion", "sourceType", "schemaVersion", "storageMode",
            "market", "frequency", "timeZone", "adjustmentModes", "capabilities",
            "coverage", "components", "executionMappings", "sourceCutoffs",
            "qualityStatus", "pointInTime",
            "latestCompleteTradingDate", "commonBacktestEnd", "generatedAt");
    private static final List<String> VERSIONED_BASE_EXECUTION_FIELDS = List.of("adjustmentSources");

    private ExecutionManifestProjection() {
    }

    public static Map<String, Object> forExecution(Map<String, Object> manifest,
                                                   String sourceManifestHash,
                                                   ObjectMapper mapper) {
        if (manifest == null) {
            throw new IllegalArgumentException("dataset Manifest is required");
        }
        Map<String, Object> copied = mapper.convertValue(
                manifest, new TypeReference<LinkedHashMap<String, Object>>() { });
        if (!"v2".equals(String.valueOf(copied.get("schemaVersion")))) {
            return copied;
        }
        if (sourceManifestHash == null || sourceManifestHash.isBlank()) {
            throw new IllegalArgumentException("sourceManifestHash is required for v2 execution");
        }

        Map<String, Object> projection = new LinkedHashMap<>();
        for (String field : EXECUTION_FIELDS) {
            if (copied.containsKey(field)) projection.put(field, copied.get(field));
        }
        boolean versionedBase = "versioned_base".equals(String.valueOf(copied.get("storageMode")));
        if (versionedBase) {
            for (String field : VERSIONED_BASE_EXECUTION_FIELDS) {
                if (copied.containsKey(field)) projection.put(field, copied.get(field));
            }
        }
        projection.put("projectionVersion", versionedBase
                ? VERSIONED_BASE_PROJECTION_VERSION : VERSIONED_VIEW_PROJECTION_VERSION);
        projection.put("sourceManifestHash", sourceManifestHash);
        projection.put("projectionHash", ManifestHashing.sha256Excluding(projection, "projectionHash", mapper));
        return projection;
    }
}
