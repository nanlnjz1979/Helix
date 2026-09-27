package com.helix.quant.backtest;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public record DatasetQualitySummary(
        String datasetId,
        String version,
        String qualityStatus,
        String manifestHash,
        LocalDate coverageStart,
        LocalDate coverageEnd,
        String adjustmentMode,
        List<Map<String, Object>> issues,
        String schemaVersion,
        Map<String, Object> componentCoverage,
        LocalDate latestCompleteTradingDate,
        LocalDate commonBacktestEnd,
        Map<String, Object> pointInTime) {
    public DatasetQualitySummary(String datasetId, String version, String qualityStatus, String manifestHash,
                                 LocalDate coverageStart, LocalDate coverageEnd, String adjustmentMode,
                                 List<Map<String, Object>> issues) {
        this(datasetId, version, qualityStatus, manifestHash, coverageStart, coverageEnd, adjustmentMode, issues,
                null, null, null, null, null);
    }

    public DatasetQualitySummary {
        issues = issues == null ? List.of() : List.copyOf(issues);
    }
}
