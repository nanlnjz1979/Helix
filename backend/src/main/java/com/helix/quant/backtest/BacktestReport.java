package com.helix.quant.backtest;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.OffsetDateTime;

public record BacktestReport(String reportId, String runId, String ownerId, String format,
                             BacktestReportStatus status, String content, String sha256,
                             String errorMessage, OffsetDateTime generatedAt) {
    @JsonIgnore
    @Override
    public String ownerId() {
        return ownerId;
    }
}
