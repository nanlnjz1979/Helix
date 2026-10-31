package com.helix.quant.backtest;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 数据集版本对外摘要（列表展示用），字段取自 {@code dataset_versions} 的可展示列。 */
public record DatasetVersionSummary(
        String id,
        String version,
        String manifestHash,
        String adjustmentMode,
        List<String> adjustmentModes,
        LocalDate coverageStart,
        LocalDate coverageEnd,
        String qualityStatus,
        String schemaVersion,
        Map<String, Object> componentCoverage,
        LocalDate latestCompleteTradingDate,
        LocalDate commonBacktestEnd,
        Map<String, Object> pointInTime,
        String storageMode,
        String displayName,
        String market) {
    public DatasetVersionSummary(String id, String version, String manifestHash, String adjustmentMode,
                                 LocalDate coverageStart, LocalDate coverageEnd, String qualityStatus,
                                 String schemaVersion, Map<String, Object> componentCoverage,
                                 LocalDate latestCompleteTradingDate, LocalDate commonBacktestEnd,
                                 Map<String, Object> pointInTime, String storageMode) {
        this(id, version, manifestHash, adjustmentMode,
                adjustmentMode == null ? List.of() : List.of(adjustmentMode),
                coverageStart, coverageEnd, qualityStatus, schemaVersion, componentCoverage,
                latestCompleteTradingDate, commonBacktestEnd, pointInTime, storageMode, null, null);
    }

    public DatasetVersionSummary(String id, String version, String manifestHash, String adjustmentMode,
                                 LocalDate coverageStart, LocalDate coverageEnd, String qualityStatus) {
        this(id, version, manifestHash, adjustmentMode, coverageStart, coverageEnd, qualityStatus,
                null, null, null, null, null, null);
    }
}
