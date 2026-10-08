package com.helix.quant.backtest;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 回测结果（执行侧产出的结构化结果）。
 *
 * <p>含 summary（指标）、series（曲线）、warnings（质量告警）、artifacts（产物索引）、
 * runtime（运行环境）等；{@code payloadSha256} 为整体校验和。多个构造器用于兼容不同调用方；
 * {@code withXxx} 方法返回仅替换单个字段的新实例，均以 {@link JsonIgnore} 标注不参与序列化。</p>
 */
public record BacktestResult(String resultId, String runId, String celeryTaskId, String schemaVersion, String status,
                             OffsetDateTime generatedAt, Map<String, Object> summary,
                             Map<String, Object> series, Map<String, Object> warnings,
                             Map<String, Object> artifacts, Map<String, Object> runtime,
                             String payloadSha256, String errorCode) {
    public BacktestResult(String resultId, String runId, String schemaVersion, String status,
                          OffsetDateTime generatedAt, Map<String, Object> summary,
                          Map<String, Object> series, Map<String, Object> warnings,
                          Map<String, Object> runtime, String payloadSha256) {
        this(resultId, runId, null, schemaVersion, status, generatedAt, summary, series, warnings,
                Map.of(), runtime, payloadSha256, null);
    }

    public BacktestResult(String resultId, String runId, String schemaVersion, String status,
                          OffsetDateTime generatedAt, Map<String, Object> summary,
                          Map<String, Object> series, Map<String, Object> warnings,
                          Map<String, Object> artifacts, Map<String, Object> runtime,
                          String payloadSha256) {
        this(resultId, runId, null, schemaVersion, status, generatedAt, summary, series, warnings,
                artifacts, runtime, payloadSha256, null);
    }

    public BacktestResult(String resultId, String runId, String celeryTaskId, String schemaVersion, String status,
                          OffsetDateTime generatedAt, Map<String, Object> summary,
                          Map<String, Object> series, Map<String, Object> warnings,
                          Map<String, Object> runtime, String payloadSha256) {
        this(resultId, runId, celeryTaskId, schemaVersion, status, generatedAt, summary, series, warnings,
                Map.of(), runtime, payloadSha256, null);
    }

    @JsonIgnore
    public BacktestResult withChecksum(String checksum) {
        return new BacktestResult(resultId, runId, celeryTaskId, schemaVersion, status, generatedAt, summary,
                series, warnings, artifacts, runtime, checksum, errorCode);
    }

    @JsonIgnore
    public BacktestResult withStatus(String nextStatus) {
        return new BacktestResult(resultId, runId, celeryTaskId, schemaVersion, nextStatus, generatedAt, summary,
                series, warnings, artifacts, runtime, payloadSha256, errorCode);
    }

    @JsonIgnore
    public BacktestResult withArtifacts(Map<String, Object> nextArtifacts) {
        return new BacktestResult(resultId, runId, celeryTaskId, schemaVersion, status, generatedAt, summary,
                series, warnings, nextArtifacts, runtime, payloadSha256, errorCode);
    }

    @JsonIgnore
    public BacktestResult withErrorCode(String nextErrorCode) {
        return new BacktestResult(resultId, runId, celeryTaskId, schemaVersion, status, generatedAt, summary,
                series, warnings, artifacts, runtime, payloadSha256, nextErrorCode);
    }
}
