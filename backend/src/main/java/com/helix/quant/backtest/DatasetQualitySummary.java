package com.helix.quant.backtest;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 数据集版本质量摘要。
 *
 * <p>issues 为质量问题列表（构造器保证非 null）；componentCoverage 为各组件覆盖度；
 * latestCompleteTradingDate 为最新完整交易日；commonBacktestEnd 为可回测的统一截止日
 * （各标的共有的最后一个完整交易日）；pointInTime 记录数据快照的时点口径。
 */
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
