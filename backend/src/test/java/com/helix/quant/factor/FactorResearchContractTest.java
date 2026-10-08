package com.helix.quant.factor;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FactorResearchContractTest {
    @Test
    void rejectsWorkerResultWhenItDoesNotMatchFrozenRequestContract() {
        Map<String, Object> request = Map.of(
                "contractVersion", "1.0.0",
                "requestId", "request-1",
                "analysisType", "portfolio_backtest");
        Map<String, Object> result = Map.of(
                "contractVersion", "1.0.0",
                "requestId", "request-1",
                "runId", "run-1",
                "analysisType", "factor_evaluation",
                "status", "succeeded",
                "engineVersion", "engine-1",
                "summary", Map.of(),
                "warnings", java.util.List.of());

        assertThatThrownBy(() -> FactorResearchService.validateContractResult(request, "run-1", result))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("analysisType");
    }

    @Test
    void rejectsFailedWorkerResultWithIncompleteContractError() {
        Map<String, Object> request = Map.of(
                "contractVersion", "1.0.0",
                "requestId", "request-1",
                "analysisType", "factor_evaluation");
        Map<String, Object> result = Map.of(
                "contractVersion", "1.0.0",
                "requestId", "request-1",
                "runId", "run-1",
                "analysisType", "factor_evaluation",
                "status", "failed",
                "engineVersion", "engine-1",
                "summary", Map.of(),
                "warnings", List.of(),
                "error", Map.of());

        assertThatThrownBy(() -> FactorResearchService.validateContractResult(request, "run-1", result))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("error");
    }

    @Test
    void rejectsFailedWorkerResultWhenErrorEnvelopeUsesAnotherContractVersion() {
        Map<String, Object> request = Map.of(
                "contractVersion", "1.0.0",
                "requestId", "request-1",
                "analysisType", "factor_evaluation");
        Map<String, Object> result = Map.of(
                "contractVersion", "1.0.0",
                "requestId", "request-1",
                "runId", "run-1",
                "analysisType", "factor_evaluation",
                "status", "failed",
                "engineVersion", "engine-1",
                "summary", Map.of(),
                "warnings", List.of(),
                "error", Map.of("contractVersion", "2.0.0", "code", "FAILED",
                        "message", "failed", "retryable", false));

        assertThatThrownBy(() -> FactorResearchService.validateContractResult(request, "run-1", result))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("error");
    }
}
