package com.helix.quant.backtest;

import java.util.List;

/**
 * 回测数据质量报告。
 *
 * <p>{@code qualityStatus} 取值：{@code blocked}（存在阻断级告警）、
 * {@code passed_with_warnings}（仅警告）、{@code passed}（无告警）、
 * {@code unavailable}（结果非成功态）。计数为告警分级统计。</p>
 */
public record BacktestQualityReport(String runId, String executionStatus, String qualityStatus,
                                     int totalCount, int warningCount, int blockingCount,
                                     String datasetVersion, String manifestHash,
                                     List<BacktestQualityAlert> alerts) {
    public BacktestQualityReport {
        alerts = alerts == null ? List.of() : List.copyOf(alerts);
    }
}
