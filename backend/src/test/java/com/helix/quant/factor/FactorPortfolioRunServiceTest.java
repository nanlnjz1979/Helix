package com.helix.quant.factor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.entitlement.DatasetAuthorizationChecker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcOperations;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FactorPortfolioRunServiceTest {
    @Test
    void submitsFactorEvaluationUsingTheCanonicalRequestContract() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        FactorResearchGatewayClient gateway = mock(FactorResearchGatewayClient.class);
        ObjectProvider<FactorResearchGatewayClient> gatewayProvider = mock(ObjectProvider.class);
        when(gatewayProvider.getIfAvailable()).thenReturn(gateway);
        AtomicReference<Map<String, Object>> submittedSpec = new AtomicReference<>();
        when(gateway.submit(anyString(), any())).thenAnswer(invocation -> {
            submittedSpec.set(invocation.getArgument(1));
            return new FactorGatewaySubmission("gateway-1", "celery-1", "factor");
        });
        AtomicReference<String> savedSnapshot = new AtomicReference<>();

        when(jdbc.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            Object[] args = Arrays.copyOfRange(invocation.getArguments(), 1, invocation.getArguments().length);
            if (sql.contains("FROM factor_versions")) return List.of(new HashMap<>(Map.of(
                    "version_id", "factor-v1", "version_no", 3, "factor_id", "factor-1", "category", "trend",
                    "expression_json", "{\"op\":\"field\",\"name\":\"close\"}",
                    "content_hash", "hash-1", "direction", "descending", "owner_id", "owner-1", "is_builtin", true)));
            if (sql.contains("FROM dataset_versions")) {
                Map<String, Object> manifest = executionManifest(mapper);
                return List.of(new HashMap<>(Map.of(
                        "id", "daily", "version", "v1", "manifestHash", manifest.get("manifestHash"),
                        "adjustment_mode", "none", "coverage_start", "2024-01-01",
                        "coverage_end", "2026-12-31", "manifest_json", mapper.writeValueAsString(manifest))));
            }
            if (sql.contains("idempotency_key")) return List.of();
            if (sql.contains("WHERE run_id=? AND owner_id=?")) return List.of(Map.of(
                    "run_id", args[0], "status", "queued", "progress", 0, "stage", "queued",
                    "request_snapshot", savedSnapshot.get()));
            throw new AssertionError("Unexpected SQL: " + sql);
        });
        when(jdbc.update(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            Object[] args = Arrays.copyOfRange(invocation.getArguments(), 1, invocation.getArguments().length);
            if (sql.contains("INSERT INTO factor_research_runs")) savedSnapshot.set((String) args[5]);
            return 1;
        });

        FactorResearchService service = new FactorResearchService(jdbc, mapper, new FactorExpressionValidator(mapper),
                mock(DatasetAuthorizationChecker.class), gatewayProvider);
        service.createRun("owner-1", "evaluation-key", new FactorResearchRunRequest("factor-v1", "daily", "v1",
                Map.of("type", "index", "indexCode", "000300"), LocalDate.parse("2025-01-01"),
                LocalDate.parse("2025-12-31"), 5, "hfq", Map.of()));

        assertThat(submittedSpec.get()).containsEntry("contractVersion", "1.0.0")
                .containsEntry("analysisType", "factor_evaluation")
                .doesNotContainKeys("schemaVersion", "factorVersionId", "factorHash", "expression");
        assertThat(submittedSpec.get().get("requestId")).isNotNull();
        assertThat(submittedSpec.get().get("runId")).isNotNull();
        assertThat(submittedSpec.get().get("universe")).isEqualTo(Map.of(
                "type", "index", "indexCode", "000300", "membershipMode", "latest_constituents_fixed"));
        Map<?, ?> factor = (Map<?, ?>) submittedSpec.get().get("factor");
        assertThat(factor.get("versionId")).isEqualTo("factor-v1");
        assertThat(factor.get("version")).isEqualTo(3);
        assertThat(factor.get("categoryId")).isEqualTo("trend");
        assertThat(factor.get("contentHash")).isEqualTo("hash-1");
        Map<?, ?> timeoutPolicy = (Map<?, ?>) submittedSpec.get().get("timeoutPolicy");
        assertThat(timeoutPolicy.get("mode")).isEqualTo("server_estimated");
        assertThat(timeoutPolicy.get("estimatedSeconds")).isEqualTo(submittedSpec.get().get("limits") instanceof Map<?, ?> limits
                ? limits.get("wallSeconds") : null);
        assertThat((Integer) timeoutPolicy.get("estimatedSeconds")).isBetween(300, 3600);
        Map<?, ?> datasetSpec = (Map<?, ?>) submittedSpec.get().get("dataset");
        assertThat(datasetSpec.get("adjustmentMode")).isEqualTo("hfq");
        @SuppressWarnings("unchecked")
        Map<String, Object> projectedManifest = (Map<String, Object>) datasetSpec.get("manifest");
        assertThat(projectedManifest).containsEntry("projectionVersion", "1")
                .containsEntry("sourceManifestHash", datasetSpec.get("manifestHash"))
                .doesNotContainKeys("structureCatalog", "componentsDdlHash", "rowCounts");
        assertThat(projectedManifest.get("projectionHash")).asString().startsWith("sha256:");
        assertThat(projectedManifest.toString()).doesNotContain("CREATE TABLE").doesNotContain("ddlHash");
    }

    @Test
    void rejectsCatalogOnlyDatasetBeforePersistingOrSubmittingAFactorRun() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        FactorResearchGatewayClient gateway = mock(FactorResearchGatewayClient.class);
        ObjectProvider<FactorResearchGatewayClient> gatewayProvider = mock(ObjectProvider.class);
        when(gatewayProvider.getIfAvailable()).thenReturn(gateway);

        when(jdbc.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("FROM factor_versions")) return List.of(new HashMap<>(Map.of(
                    "version_id", "factor-v1", "version_no", 3, "factor_id", "factor-1", "category", "trend",
                    "expression_json", "{\"op\":\"field\",\"name\":\"close\"}",
                    "content_hash", "hash-1", "direction", "descending", "owner_id", "owner-1", "is_builtin", true)));
            if (sql.contains("FROM dataset_versions")) {
                Map<String, Object> manifest = catalogOnlyManifest(mapper);
                return List.of(new HashMap<>(Map.of(
                        "id", "financials", "version", "v1", "manifestHash", manifest.get("manifestHash"),
                        "adjustment_mode", "none", "coverage_start", "2024-01-01",
                        "coverage_end", "2026-12-31", "manifest_json", mapper.writeValueAsString(manifest))));
            }
            throw new AssertionError("Unexpected SQL before capability rejection: " + sql);
        });

        FactorResearchService service = new FactorResearchService(jdbc, mapper, new FactorExpressionValidator(mapper),
                mock(DatasetAuthorizationChecker.class), gatewayProvider);

        assertThatThrownBy(() -> service.createRun("owner-1", "evaluation-key",
                new FactorResearchRunRequest("factor-v1", "financials", "v1",
                        Map.of("type", "index", "indexCode", "000300"), LocalDate.parse("2025-01-01"),
                        LocalDate.parse("2025-12-31"), 5, "none", Map.of())))
                .isInstanceOf(DatasetCapabilityUnsupportedException.class)
                .hasMessageContaining("backtestDailyExecution");
        verifyNoInteractions(gateway);
    }

    @Test
    void snapshotsPortfolioSpecAndSubmitsOnlyOnceForTheSameIdempotencyKey() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        FactorResearchGatewayClient gateway = mock(FactorResearchGatewayClient.class);
        ObjectProvider<FactorResearchGatewayClient> gatewayProvider = mock(ObjectProvider.class);
        when(gatewayProvider.getIfAvailable()).thenReturn(gateway);
        AtomicReference<Map<String, Object>> submittedSpec = new AtomicReference<>();
        when(gateway.submit(anyString(), any())).thenAnswer(invocation -> {
            submittedSpec.set(invocation.getArgument(1));
            return new FactorGatewaySubmission("gateway-1", "celery-1", "factor");
        });
        AtomicReference<String> savedSnapshot = new AtomicReference<>();

        when(jdbc.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            Object[] args = Arrays.copyOfRange(invocation.getArguments(), 1, invocation.getArguments().length);
            if (sql.contains("FROM factor_versions")) return List.of(new HashMap<>(Map.of(
                    "version_id", "factor-v1", "version_no", 3, "factor_id", "factor-1", "category", "trend",
                    "expression_json", "{\"op\":\"field\",\"name\":\"close\"}",
                    "content_hash", "hash-1", "direction", "descending", "owner_id", "owner-1", "is_builtin", true)));
            if (sql.contains("FROM dataset_versions")) return List.of(new HashMap<>(Map.of(
                    "id", "daily", "version", "v1", "manifestHash", "manifest-hash", "adjustment_mode", "none",
                    "coverage_start", "2024-01-01", "coverage_end", "2026-12-31", "manifest_json", "{}")));
            if (sql.contains("idempotency_key")) {
                return savedSnapshot.get() == null ? List.of() : List.of(Map.of("run_id", "fr_saved", "request_snapshot", savedSnapshot.get()));
            }
            if (sql.contains("WHERE run_id=? AND owner_id=?")) return List.of(Map.of(
                    "run_id", args[0], "status", "queued", "progress", 0, "stage", "queued",
                    "request_snapshot", savedSnapshot.get()));
            throw new AssertionError("Unexpected SQL: " + sql);
        });
        when(jdbc.update(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            Object[] args = Arrays.copyOfRange(invocation.getArguments(), 1, invocation.getArguments().length);
            if (sql.contains("INSERT INTO factor_research_runs")) savedSnapshot.set((String) args[5]);
            return 1;
        });

        FactorResearchService service = new FactorResearchService(jdbc, mapper, new FactorExpressionValidator(mapper),
                mock(DatasetAuthorizationChecker.class), gatewayProvider);
        FactorPortfolioRunRequest request = new FactorPortfolioRunRequest("factor-v1", "daily", "v1",
                LocalDate.parse("2025-01-01"),
                LocalDate.parse("2025-12-31"), "none", "monthly", 30, "equal", "000300");

        Map<String, Object> first = service.createPortfolioRun("owner-1", "portfolio-key", request);
        Map<String, Object> second = service.createPortfolioRun("owner-1", "portfolio-key", request);

        assertThat(first).containsEntry("analysisType", "portfolio_backtest");
        assertThat(second).containsEntry("runId", "fr_saved");
        assertThat(mapper.readTree(savedSnapshot.get()).path("analysisType").asText()).isEqualTo("portfolio_backtest");
        assertThat(mapper.readTree(savedSnapshot.get()).path("universe").path("type").asText())
                .isEqualTo("all_observed_symbols");
        assertThat(mapper.readTree(savedSnapshot.get()).path("portfolio").path("rebalanceFrequency").asText()).isEqualTo("monthly");
        assertThat(mapper.readTree(savedSnapshot.get()).path("portfolio").path("holdingCount").asInt()).isEqualTo(30);
        assertThat(mapper.readTree(savedSnapshot.get()).path("portfolio").path("costModel").asText()).isEqualTo("none");
        assertThat(mapper.readTree(savedSnapshot.get()).path("timeoutPolicy").path("estimatedSeconds").asInt())
                .isEqualTo(((Number) ((Map<?, ?>) submittedSpec.get().get("timeoutPolicy")).get("estimatedSeconds")).intValue());
        assertThat(submittedSpec.get()).containsEntry("contractVersion", "1.0.0");
        assertThat(submittedSpec.get()).containsEntry("analysisType", "portfolio_backtest");
        Map<?, ?> portfolioTimeoutPolicy = (Map<?, ?>) submittedSpec.get().get("timeoutPolicy");
        assertThat((Integer) portfolioTimeoutPolicy.get("estimatedSeconds")).isBetween(300, 3600);
        Map<?, ?> factorSpec = (Map<?, ?>) submittedSpec.get().get("factor");
        assertThat(factorSpec.get("factorId")).isEqualTo("factor-1");
        assertThat(factorSpec.get("versionId")).isEqualTo("factor-v1");
        assertThat(factorSpec.get("version")).isEqualTo(3);
        assertThat(factorSpec.get("categoryId")).isEqualTo("trend");
        assertThat(submittedSpec.get()).doesNotContainKeys("factorVersionId", "factorHash", "expression", "schemaVersion");
        org.mockito.Mockito.verify(gateway).submit(anyString(), any());
    }

    @Test
    void submitsCostAwareWalkForwardSpecAndBudgetsEachValidationWindow() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        FactorResearchGatewayClient gateway = mock(FactorResearchGatewayClient.class);
        ObjectProvider<FactorResearchGatewayClient> gatewayProvider = mock(ObjectProvider.class);
        when(gatewayProvider.getIfAvailable()).thenReturn(gateway);
        AtomicReference<Map<String, Object>> submittedSpec = new AtomicReference<>();
        when(gateway.submit(anyString(), any())).thenAnswer(invocation -> {
            submittedSpec.set(invocation.getArgument(1));
            return new FactorGatewaySubmission("gateway-wf", "celery-wf", "factor");
        });
        AtomicReference<String> savedSnapshot = new AtomicReference<>();

        when(jdbc.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            Object[] args = Arrays.copyOfRange(invocation.getArguments(), 1, invocation.getArguments().length);
            if (sql.contains("FROM factor_versions")) return List.of(new HashMap<>(Map.of(
                    "version_id", "factor-v1", "version_no", 3, "factor_id", "factor-1", "category", "trend",
                    "expression_json", "{\"op\":\"field\",\"name\":\"close\"}",
                    "content_hash", "hash-1", "direction", "descending", "owner_id", "owner-1", "is_builtin", true)));
            if (sql.contains("FROM dataset_versions")) return List.of(new HashMap<>(Map.of(
                    "id", "daily", "version", "v1", "manifestHash", "manifest-hash", "adjustment_mode", "none",
                    "coverage_start", "2024-01-01", "coverage_end", "2026-12-31", "manifest_json", "{}")));
            if (sql.contains("idempotency_key")) return List.of();
            if (sql.contains("WHERE run_id=? AND owner_id=?")) return List.of(Map.of(
                    "run_id", args[0], "status", "queued", "progress", 0, "stage", "queued",
                    "request_snapshot", savedSnapshot.get()));
            throw new AssertionError("Unexpected SQL: " + sql);
        });
        when(jdbc.update(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            Object[] args = Arrays.copyOfRange(invocation.getArguments(), 1, invocation.getArguments().length);
            if (sql.contains("INSERT INTO factor_research_runs")) savedSnapshot.set((String) args[5]);
            return 1;
        });

        FactorResearchService service = new FactorResearchService(jdbc, mapper, new FactorExpressionValidator(mapper),
                mock(DatasetAuthorizationChecker.class), gatewayProvider);
        FactorPortfolioRunRequest request = new FactorPortfolioRunRequest(
                "factor-v1", "daily", "v1", Map.of("type", "index", "indexCode", "000300"),
                LocalDate.parse("2024-01-01"),
                LocalDate.parse("2026-12-31"), "none", "monthly", 30, "equal", "000300",
                "cn_a_share",
                new FactorPortfolioRunRequest.Execution(2_000_000d, 0.0003d, 5d, 0.001d,
                        0.00001d, 100, 8d, 0.05d),
                new FactorPortfolioRunRequest.WalkForward(true, 12, 6, 6,
                        List.of(20, 30), List.of("weekly", "monthly")),
                new FactorPortfolioRunRequest.Acceptance(0.35d, 3, true));

        service.createPortfolioRun("owner-1", "portfolio-wf-key", request);

        var snapshot = mapper.readTree(savedSnapshot.get());
        assertThat(snapshot.path("universe").path("type").asText()).isEqualTo("index");
        assertThat(snapshot.path("universe").path("indexCode").asText()).isEqualTo("000300");
        assertThat(snapshot.path("idempotencyRequest").path("universe").path("type").asText()).isEqualTo("index");
        assertThat(snapshot.path("idempotencyRequest").path("universe").path("indexCode").asText()).isEqualTo("000300");
        assertThat(snapshot.path("portfolio").path("costModel").asText()).isEqualTo("cn_a_share");
        assertThat(snapshot.path("portfolio").path("execution").path("initialCapital").asDouble()).isEqualTo(2_000_000d);
        assertThat(snapshot.path("portfolio").path("walkForward").path("enabled").asBoolean()).isTrue();
        assertThat(snapshot.path("portfolio").path("walkForward").path("candidateHoldingCounts").size()).isEqualTo(2);
        assertThat(snapshot.path("portfolio").path("acceptance").path("targetAnnualizedReturn").asDouble()).isEqualTo(0.35d);
        assertThat(snapshot.path("idempotencyRequest").path("portfolio").path("execution").path("lotSize").asInt()).isEqualTo(100);
        assertThat(snapshot.path("timeoutPolicy").path("estimateVersion").asText()).isEqualTo("v2");
        assertThat(snapshot.path("timeoutPolicy").path("estimatedSeconds").asInt()).isGreaterThan(300);
        assertThat(submittedSpec.get().get("universe")).isEqualTo(Map.of(
                "type", "index", "indexCode", "000300", "membershipMode", "latest_constituents_fixed"));
        assertThat(submittedSpec.get().get("portfolio")).isEqualTo(mapper.convertValue(
                snapshot.path("portfolio"), Map.class));
    }

    private static Map<String, Object> executionManifest(ObjectMapper mapper) throws Exception {
        Map<String, Object> manifest = new HashMap<>();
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
        manifest.put("componentsDdlHash", "sha256:" + "1".repeat(64));
        manifest.put("rowCounts", Map.of("stock_daily", 100));
        manifest.put("structureCatalog", Map.of(
                "database", "default",
                "objects", List.of(Map.of("name", "stock_daily", "ddl", "CREATE TABLE stock_daily"))));
        manifest.put("qualityStatus", "passed");
        manifest.put("pointInTime", Map.of("financials", false, "indexConstituents", false));
        manifest.put("latestCompleteTradingDate", "2026-12-31");
        manifest.put("commonBacktestEnd", "2026-12-31");
        manifest.put("generatedAt", "2026-08-11T22:00:00+08:00");
        manifest.put("manifestHash", "sha256:" + mapper.writeValueAsString(manifest).hashCode());
        return manifest;
    }

    private static Map<String, Object> catalogOnlyManifest(ObjectMapper mapper) throws Exception {
        Map<String, Object> manifest = new HashMap<>();
        manifest.put("sourceType", "clickhouse");
        manifest.put("datasetId", "financials");
        manifest.put("releaseVersion", "v1");
        manifest.put("schemaVersion", "v2");
        manifest.put("capabilities", Map.of("backtestDailyExecution", false, "catalogOnly", true));
        manifest.put("coverage", Map.of("start", "2024-01-01", "end", "2026-12-31"));
        manifest.put("components", Map.of("financial", Map.of("database", "default", "tables", List.of("stock_fin"))));
        manifest.put("structureCatalog", Map.of("database", "default", "objects", List.of()));
        manifest.put("manifestHash", "sha256:" + mapper.writeValueAsString(manifest).hashCode());
        return manifest;
    }
}
