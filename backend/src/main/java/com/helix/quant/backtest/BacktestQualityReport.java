package com.helix.quant.backtest;

import java.util.List;

public record BacktestQualityReport(String runId, String executionStatus, String qualityStatus,
                                     int totalCount, int warningCount, int blockingCount,
                                     String datasetVersion, String manifestHash,
                                     List<BacktestQualityAlert> alerts) {
    public BacktestQualityReport {
        alerts = alerts == null ? List.of() : List.copyOf(alerts);
    }
}
