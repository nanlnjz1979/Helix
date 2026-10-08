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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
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
        service.createRun("owner-1", "evaluation-key", new FactorResearchRunRequest("factor-v1", "daily", "v1",
                Map.of("type", "index", "indexCode", "000300"), LocalDate.parse("2025-01-01"),
                LocalDate.parse("2025-12-31"), 5, "none", Map.of()));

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
}
