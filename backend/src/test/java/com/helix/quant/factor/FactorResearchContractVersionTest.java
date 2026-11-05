package com.helix.quant.factor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.admin.ManifestHashing;
import com.helix.quant.entitlement.DatasetAuthorizationChecker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcOperations;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FactorResearchContractVersionTest {
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final JdbcOperations jdbc = mock(JdbcOperations.class);
    private final FactorResearchGatewayClient gateway = mock(FactorResearchGatewayClient.class);
    private final ObjectProvider<FactorResearchGatewayClient> gatewayProvider = mock(ObjectProvider.class);
    private final DatasetAuthorizationChecker authorization = mock(DatasetAuthorizationChecker.class);
    private final AtomicReference<Map<String, Object>> submittedSpec = new AtomicReference<>();
    private final AtomicReference<String> savedSnapshot = new AtomicReference<>();

    @Test
    void mainVersionedBaseDatasetUsesContract12() throws Exception {
        stubDatasets(baseDailyManifest(), null, baseIndexManifest());
        service().createRun("owner-1", "evaluation-base-key", evaluationRequest(null, null));

        assertThat(submittedSpec.get()).containsEntry("contractVersion", "1.2.0");
        Map<?, ?> manifest = (Map<?, ?>) datasetSpec().get("manifest");
        assertThat(manifest.get("storageMode")).isEqualTo("versioned_base");
        assertThat(manifest.get("projectionVersion")).isEqualTo("2");
        assertThat(manifest.get("sourceCutoffs")).isEqualTo(Map.of("stock_daily", "202", "fq_factor", "101"));
        assertThat(manifest.get("adjustmentSources")).isEqualTo(baseAdjustmentSources());
        Map<String, Object> indexComponent = castMap(auxiliaryComponent("indexConstituents"));
        assertThat(indexComponent)
                .containsEntry("id", "cn-index-daily")
                .containsEntry("version", "2026-10-30")
                .containsEntry("storageMode", "versioned_base")
                .containsEntry("pointInTime", false)
                .containsEntry("executionMappings", Map.of("indexConstituents", "index_constituent"));
        assertThat(indexComponent.get("sourceCutoffs")).isEqualTo(indexCutoffs());
        assertThat(indexComponent.get("projectionHash")).isEqualTo(
                ManifestHashing.sha256Excluding(indexComponent, "projectionHash", mapper));
        verify(authorization).requireAccess("owner-1", "cn-index-daily", "2026-10-30");
    }

    @Test
    void versionedBaseWithoutIndexUniverseStillEmitsEmptyAuxiliaryComponents() throws Exception {
        stubDatasets(baseDailyManifest(), null, baseIndexManifest());
        FactorResearchRunRequest request = new FactorResearchRunRequest(
                "factor-v1", "daily", "v1", Map.of("type", "symbols", "symbols", List.of("600000")),
                LocalDate.parse("2025-01-01"), LocalDate.parse("2025-12-31"), 5, "qfq", Map.of());

        service().createRun("owner-1", "evaluation-empty-aux-key", request);

        assertThat(submittedSpec.get()).containsEntry("contractVersion", "1.2.0");
        assertThat(datasetSpec().get("auxiliaryComponents")).isEqualTo(List.of());
    }

    @Test
    void financialVersionedBaseProjectsCutoffsBeforeHashing() throws Exception {
        stubDatasets(currentViewDailyManifest(), baseFinancialManifest());
        service().createRun("owner-1", "financial-base-key", evaluationRequest("financials", "v1"));

        assertThat(submittedSpec.get()).containsEntry("contractVersion", "1.2.0");
        Map<String, Object> component = castMap(financialComponent());
        assertThat(component).containsOnlyKeys(
                "role", "id", "version", "manifestHash", "projectionHash", "coverage",
                "qualityStatus", "pointInTime", "executionMappings", "storageMode", "sourceCutoffs");
        assertThat(component.get("storageMode")).isEqualTo("versioned_base");
        assertThat(component.get("sourceCutoffs")).isEqualTo(Map.of("stock_fin", "303"));
        assertThat(component.get("projectionHash")).isEqualTo(
                ManifestHashing.sha256Excluding(castMap(component), "projectionHash", mapper));
    }

    @Test
    void changingFinancialSourceCutoffChangesProjectionHash() throws Exception {
        stubDatasets(currentViewDailyManifest(), baseFinancialManifest());
        service().createRun("owner-1", "financial-hash-key", evaluationRequest("financials", "v1"));

        Map<String, Object> original = castMap(financialComponent());
        String originalHash = String.valueOf(original.get("projectionHash"));
        Map<String, Object> tampered = new LinkedHashMap<>(original);
        tampered.put("sourceCutoffs", Map.of("stock_fin", "304"));

        assertThat(ManifestHashing.sha256Excluding(tampered, "projectionHash", mapper))
                .isNotEqualTo(originalHash);
    }

    @Test
    void financialVersionedViewKeepsContract11AndLegacyProjection() throws Exception {
        stubDatasets(currentViewDailyManifest(), viewFinancialManifest());
        service().createRun("owner-1", "financial-view-key", evaluationRequest("financials", "v1"));

        assertThat(submittedSpec.get()).containsEntry("contractVersion", "1.1.0");
        assertThat(castMap(financialComponent())).containsOnlyKeys(
                "role", "id", "version", "manifestHash", "projectionHash", "coverage",
                "qualityStatus", "pointInTime", "executionMappings");
    }

    @Test
    void portfolioRunOnVersionedBaseDatasetUsesContract12() throws Exception {
        stubDatasets(baseDailyManifest(), null, baseIndexManifest());
        service().createPortfolioRun("owner-1", "portfolio-base-key", new FactorPortfolioRunRequest(
                "factor-v1", "daily", "v1", LocalDate.parse("2025-01-01"),
                LocalDate.parse("2025-12-31"), "qfq", "monthly", 30, "equal", "000300"));

        assertThat(submittedSpec.get()).containsEntry("contractVersion", "1.2.0");
        Map<?, ?> manifest = (Map<?, ?>) datasetSpec().get("manifest");
        assertThat(manifest.get("projectionVersion")).isEqualTo("2");
        Map<String, Object> benchmarkComponent = castMap(auxiliaryComponent("marketIndexDaily"));
        assertThat(benchmarkComponent)
                .containsEntry("id", "cn-index-daily")
                .containsEntry("pointInTime", false)
                .containsEntry("executionMappings", Map.of("marketIndexDaily", "index_daily"));
        assertThat(benchmarkComponent.get("projectionHash")).isEqualTo(
                ManifestHashing.sha256Excluding(benchmarkComponent, "projectionHash", mapper));
    }

    @Test
    void portfolioVersionedBaseIndexUniverseReusesIndexDatasetQueryForBothRoles() throws Exception {
        stubDatasets(baseDailyManifest(), null, baseIndexManifest());
        FactorPortfolioRunRequest request = new FactorPortfolioRunRequest(
                "factor-v1", "daily", "v1", Map.of("type", "index", "indexCode", "000300"),
                LocalDate.parse("2025-01-01"), LocalDate.parse("2025-12-31"), "qfq",
                "monthly", 30, "equal", "000300", "none", null, null, null);

        service().createPortfolioRun("owner-1", "portfolio-two-index-roles-key", request);

        List<?> components = (List<?>) datasetSpec().get("auxiliaryComponents");
        assertThat(components.stream()
                .map(component -> String.valueOf(((Map<?, ?>) component).get("role")))
                .toList()).containsExactlyInAnyOrder("indexConstituents", "marketIndexDaily");
        verify(jdbc, times(1)).queryForList(anyString(), eq("cn-index-daily"));
        verify(authorization, times(1)).requireAccess("owner-1", "cn-index-daily", "2026-10-30");
    }

    @Test
    void versionedBaseIndexUniverseRejectsMissingRoleMapping() throws Exception {
        Map<String, Object> indexManifest = baseIndexManifest();
        indexManifest.put("executionMappings", Map.of(
                "daily", Map.of(), "auxiliary", Map.of("marketIndexDaily", "index_daily")));
        indexManifest.put("manifestHash", manifestHash(indexManifest));
        stubDatasets(baseDailyManifest(), null, indexManifest);

        assertThatThrownBy(() -> service().createRun(
                "owner-1", "evaluation-missing-index-role-key", evaluationRequest(null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("indexConstituents");
    }

    private FactorResearchService service() {
        when(gatewayProvider.getIfAvailable()).thenReturn(gateway);
        when(gateway.submit(anyString(), any())).thenAnswer(invocation -> {
            submittedSpec.set(invocation.getArgument(1));
            return new FactorGatewaySubmission("gateway-1", "celery-1", "factor");
        });
        return new FactorResearchService(jdbc, mapper, new FactorExpressionValidator(mapper),
                authorization, gatewayProvider);
    }

    private void stubDatasets(Map<String, Object> dailyManifest,
                              Map<String, Object> financialManifest) throws Exception {
        stubDatasets(dailyManifest, financialManifest, null);
    }

    private void stubDatasets(Map<String, Object> dailyManifest,
                              Map<String, Object> financialManifest,
                              Map<String, Object> indexManifest) throws Exception {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            Object[] args = Arrays.copyOfRange(invocation.getArguments(), 1, invocation.getArguments().length);
            if (sql.contains("FROM factor_versions")) {
                return List.of(new HashMap<>(Map.of(
                        "version_id", "factor-v1", "version_no", 3, "factor_id", "factor-1",
                        "category", "trend", "expression_json", "{\"op\":\"field\",\"name\":\"close\"}",
                        "content_hash", "sha256:" + "a".repeat(64), "direction", "descending",
                        "owner_id", "owner-1", "is_builtin", true)));
            }
            if (sql.contains("FROM dataset_versions")) {
                if (sql.contains("ORDER BY registered_at")) {
                    if ("cn-index-daily".equals(args[0])) {
                        if (indexManifest == null) return List.of();
                        return List.of(datasetRow("cn-index-daily", "2026-10-30", indexManifest));
                    }
                    throw new AssertionError("Unexpected auxiliary dataset query: " + args[0]);
                }
                if ("financials".equals(args[0])) {
                    if (financialManifest == null) return List.of();
                    return List.of(datasetRow("financials", "v1", financialManifest));
                }
                if ("daily".equals(args[0])) {
                    if (dailyManifest == null) return List.of();
                    return List.of(datasetRow("daily", "v1", dailyManifest));
                }
                throw new AssertionError("Unexpected dataset query: " + args[0]);
            }
            if (sql.contains("idempotency_key")) return List.of();
            if (sql.contains("WHERE run_id=? AND owner_id=?")) {
                return List.of(Map.of(
                        "run_id", args[0], "status", "queued", "progress", 0, "stage", "queued",
                        "request_snapshot", savedSnapshot.get()));
            }
            throw new AssertionError("Unexpected SQL: " + sql);
        });
        when(jdbc.update(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            Object[] args = Arrays.copyOfRange(invocation.getArguments(), 1, invocation.getArguments().length);
            if (sql.contains("INSERT INTO factor_research_runs")) savedSnapshot.set((String) args[5]);
            return 1;
        });
    }

    private Map<String, Object> datasetRow(String id, String version, Map<String, Object> manifest) throws Exception {
        return new HashMap<>(Map.of(
                "id", id, "version", version, "manifestHash", manifest.get("manifestHash"),
                "adjustment_mode", "none", "coverage_start", "2024-01-01",
                "coverage_end", "2026-12-31", "manifest_json", mapper.writeValueAsString(manifest)));
    }

    private FactorResearchRunRequest evaluationRequest(String financialId, String financialVersion) {
        return new FactorResearchRunRequest(
                "factor-v1", "daily", "v1", Map.of("type", "index", "indexCode", "000300"),
                LocalDate.parse("2025-01-01"), LocalDate.parse("2025-12-31"), 5, "qfq", Map.of(),
                financialId, financialVersion);
    }

    private Map<?, ?> datasetSpec() {
        return (Map<?, ?>) submittedSpec.get().get("dataset");
    }

    private Map<?, ?> financialComponent() {
        return auxiliaryComponent("financialMetrics");
    }

    private Map<?, ?> auxiliaryComponent(String role) {
        List<?> components = (List<?>) datasetSpec().get("auxiliaryComponents");
        return components.stream()
                .map(Map.class::cast)
                .filter(component -> role.equals(component.get("role")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing auxiliary role: " + role));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Map<?, ?> value) {
        return (Map<String, Object>) value;
    }

    private Map<String, Object> baseDailyManifest() throws Exception {
        Map<String, Object> manifest = currentViewDailyManifest();
        manifest.put("storageMode", "versioned_base");
        manifest.put("sourceCutoffs", Map.of("stock_daily", "202", "fq_factor", "101"));
        manifest.put("executionMappings", Map.of(
                "daily", Map.of("none", "stock_daily", "qfq", "stock_daily", "hfq", "stock_daily"),
                "auxiliary", Map.of()));
        manifest.put("adjustmentSources", baseAdjustmentSources());
        manifest.put("manifestHash", manifestHash(manifest));
        return manifest;
    }

    private Map<String, Object> baseIndexManifest() throws Exception {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("sourceType", "clickhouse");
        manifest.put("datasetId", "cn-index-daily");
        manifest.put("releaseVersion", "2026-10-30");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "versioned_base");
        manifest.put("capabilities", Map.of("backtestDailyExecution", false, "catalogOnly", true));
        manifest.put("coverage", Map.of("start", "2024-01-01", "end", "2026-12-31"));
        manifest.put("sourceCutoffs", indexCutoffs());
        manifest.put("executionMappings", Map.of(
                "daily", Map.of(),
                "auxiliary", Map.of(
                        "marketIndexDaily", "index_daily",
                        "indexConstituents", "index_constituent")));
        manifest.put("pointInTime", Map.of("indexConstituents", false));
        manifest.put("qualityStatus", "passed");
        manifest.put("manifestHash", manifestHash(manifest));
        return manifest;
    }

    private Map<String, String> indexCutoffs() {
        return Map.of("index_daily", "404", "index_constituent", "405");
    }

    private Map<String, Object> currentViewDailyManifest() throws Exception {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("sourceType", "clickhouse");
        manifest.put("datasetId", "daily");
        manifest.put("releaseVersion", "v1");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "current_view");
        manifest.put("market", "CN_A_SHARE");
        manifest.put("frequency", "1d");
        manifest.put("timeZone", "Asia/Shanghai");
        manifest.put("adjustmentModes", List.of("none", "qfq", "hfq"));
        manifest.put("capabilities", Map.of("backtestDailyExecution", true, "catalogOnly", false));
        manifest.put("coverage", Map.of("start", "2024-01-01", "end", "2026-12-31"));
        manifest.put("components", Map.of("daily", Map.of("database", "default", "tables", Map.of(
                "none", "stock_daily", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"))));
        manifest.put("qualityStatus", "passed");
        manifest.put("pointInTime", Map.of("financials", false, "indexConstituents", false));
        manifest.put("manifestHash", manifestHash(manifest));
        return manifest;
    }

    private Map<String, Object> baseFinancialManifest() throws Exception {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("sourceType", "clickhouse");
        manifest.put("datasetId", "financials");
        manifest.put("releaseVersion", "v1");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "versioned_base");
        manifest.put("capabilities", Map.of("backtestDailyExecution", false, "catalogOnly", true));
        manifest.put("coverage", Map.of("start", "2024-01-01", "end", "2026-12-31"));
        manifest.put("components", Map.of("financial", Map.of(
                "database", "default", "tables", List.of("stock_fin"),
                "storageMode", "versioned_base", "sourceCutoffs", Map.of("stock_fin", "303"))));
        manifest.put("sourceCutoffs", Map.of("stock_fin", "303"));
        manifest.put("executionMappings", Map.of(
                "daily", Map.of(), "auxiliary", Map.of("financialMetrics", "stock_fin")));
        manifest.put("manifestHash", manifestHash(manifest));
        return manifest;
    }

    private Map<String, Object> viewFinancialManifest() throws Exception {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("sourceType", "clickhouse");
        manifest.put("datasetId", "financials");
        manifest.put("releaseVersion", "v1");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "versioned_view");
        manifest.put("capabilities", Map.of("backtestDailyExecution", false, "catalogOnly", true));
        manifest.put("coverage", Map.of("start", "2024-01-01", "end", "2026-12-31"));
        manifest.put("components", Map.of("financial", Map.of("database", "default", "tables", List.of("stock_fin"))));
        manifest.put("sourceCutoffs", Map.of("stock_fin", "303"));
        manifest.put("executionMappings", Map.of(
                "daily", Map.of(), "auxiliary", Map.of("financialMetrics", "stock_fin")));
        manifest.put("manifestHash", manifestHash(manifest));
        return manifest;
    }

    private Map<String, Object> baseAdjustmentSources() {
        return Map.of(
                "none", Map.of("price", "stock_daily"),
                "qfq", Map.of("price", "stock_daily", "factor", "fq_factor"),
                "hfq", Map.of("price", "stock_daily", "factor", "fq_factor"));
    }

    private String manifestHash(Map<String, Object> manifest) {
        return ManifestHashing.sha256(manifest, mapper);
    }
}
