package com.helix.quant.dataset;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ExecutionManifestProjectionTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void projectsVersionedBaseManifestWithProjectionVersionTwoAndAdjustmentSources() {
        Map<String, Object> adjustmentSources = Map.of(
                "none", Map.of("price", "stock_daily"),
                "qfq", Map.of("price", "stock_daily", "factor", "fq_factor"),
                "hfq", Map.of("price", "stock_daily", "factor", "fq_factor"));
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("datasetId", "cn-stock-daily");
        manifest.put("releaseVersion", "2026-11-03");
        manifest.put("sourceType", "clickhouse");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "versioned_base");
        manifest.put("adjustmentModes", List.of("none", "qfq", "hfq"));
        manifest.put("capabilities", Map.of("backtestDailyExecution", true, "catalogOnly", false));
        manifest.put("components", Map.of("daily", Map.of("database", "default")));
        manifest.put("executionMappings", Map.of(
                "daily", Map.of("none", "stock_daily", "qfq", "stock_daily", "hfq", "stock_daily"),
                "auxiliary", Map.of()));
        manifest.put("sourceCutoffs", Map.of("stock_daily", "202", "fq_factor", "303"));
        manifest.put("adjustmentSources", adjustmentSources);

        Map<String, Object> projection = ExecutionManifestProjection.forExecution(
                manifest, "sha256:" + "a".repeat(64), MAPPER);

        assertThat(projection).containsEntry("projectionVersion", "2");
        assertThat(projection).containsEntry("adjustmentSources", adjustmentSources);
    }
}
