package com.helix.quant.backtest;

import java.time.LocalDate;
import java.util.Map;

public record DatasetVersionRecord(
        String id,
        String version,
        String manifestHash,
        String adjustmentMode,
        LocalDate coverageStart,
        LocalDate coverageEnd,
        String qualityStatus,
        String lifecycleStatus,
        String schemaVersion,
        Map<String, Object> manifestJson,
        Map<String, Object> componentCoverage,
        LocalDate latestCompleteTradingDate,
        LocalDate commonBacktestEnd,
        Map<String, Object> pointInTime,
        String storageMode,
        String displayName) {
    public DatasetVersionRecord(String id, String version, String manifestHash, String adjustmentMode,
                                LocalDate coverageStart, LocalDate coverageEnd, String qualityStatus,
                                String lifecycleStatus, String schemaVersion, Map<String, Object> manifestJson,
                                Map<String, Object> componentCoverage, LocalDate latestCompleteTradingDate,
                                LocalDate commonBacktestEnd, Map<String, Object> pointInTime, String storageMode) {
        this(id, version, manifestHash, adjustmentMode, coverageStart, coverageEnd, qualityStatus, lifecycleStatus,
                schemaVersion, manifestJson, componentCoverage, latestCompleteTradingDate, commonBacktestEnd,
                pointInTime, storageMode, null);
    }

    public DatasetVersionRecord(String id, String version, String manifestHash, String adjustmentMode,
                                LocalDate coverageStart, LocalDate coverageEnd, String qualityStatus) {
        this(id, version, manifestHash, adjustmentMode, coverageStart, coverageEnd, qualityStatus, "ready");
    }

    public DatasetVersionRecord(String id, String version, String manifestHash, String adjustmentMode,
                                LocalDate coverageStart, LocalDate coverageEnd, String qualityStatus,
                                String lifecycleStatus) {
        this(id, version, manifestHash, adjustmentMode, coverageStart, coverageEnd, qualityStatus, lifecycleStatus,
                null, null, null, null, null, null, null);
    }
}
