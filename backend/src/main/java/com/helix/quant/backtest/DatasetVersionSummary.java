package com.helix.quant.backtest;

import java.time.LocalDate;
import java.util.Map;

public record DatasetVersionSummary(
        String id,
        String version,
        String manifestHash,
        String adjustmentMode,
        LocalDate coverageStart,
        LocalDate coverageEnd,
        String qualityStatus,
        String schemaVersion,
        Map<String, Object> componentCoverage,
        LocalDate latestCompleteTradingDate,
        LocalDate commonBacktestEnd,
        Map<String, Object> pointInTime,
        String storageMode,
        String displayName) {
    public DatasetVersionSummary(String id, String version, String manifestHash, String adjustmentMode,
                                 LocalDate coverageStart, LocalDate coverageEnd, String qualityStatus,
                                 String schemaVersion, Map<String, Object> componentCoverage,
                                 LocalDate latestCompleteTradingDate, LocalDate commonBacktestEnd,
                                 Map<String, Object> pointInTime, String storageMode) {
        this(id, version, manifestHash, adjustmentMode, coverageStart, coverageEnd, qualityStatus,
                schemaVersion, componentCoverage, latestCompleteTradingDate, commonBacktestEnd, pointInTime,
                storageMode, null);
    }

    public DatasetVersionSummary(String id, String version, String manifestHash, String adjustmentMode,
                                 LocalDate coverageStart, LocalDate coverageEnd, String qualityStatus) {
        this(id, version, manifestHash, adjustmentMode, coverageStart, coverageEnd, qualityStatus,
                null, null, null, null, null, null);
    }
}
