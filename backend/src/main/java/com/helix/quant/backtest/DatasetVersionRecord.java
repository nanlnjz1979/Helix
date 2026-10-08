package com.helix.quant.backtest;

import java.time.LocalDate;
import java.util.Map;

/**
 * 数据集版本持久化记录，对应 {@code dataset_versions} 一行。
 *
 * <p>manifestHash 与 manifestJson 互为校验（见 BacktestRunService 的 Manifest 校验）；adjustmentMode
 * 为复权方式（none/qfq/hfq）；componentCoverage/latestCompleteTradingDate/commonBacktestEnd 供可回测范围
 * 与质量展示；storageMode 标识存储模式（如 clickhouse）；displayName 为展示名（可空）。
 */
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
