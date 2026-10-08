package com.helix.quant.backtest;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.OffsetDateTime;

/**
 * 回测报告。
 *
 * <p>{@code content} 为渲染后的 HTML，{@code sha256} 为其校验和。{@code ownerId} 以
 * {@link JsonIgnore} 标注，不随响应体序列化（仅内部归属校验用）。</p>
 */
public record BacktestReport(String reportId, String runId, String ownerId, String format,
                             BacktestReportStatus status, String content, String sha256,
                             String errorMessage, OffsetDateTime generatedAt) {
    @JsonIgnore
    @Override
    public String ownerId() {
        return ownerId;
    }
}
