package com.helix.quant.factor;

import java.time.LocalDate;
import java.util.Map;

/**
 * 因子评价运行请求。
 *
 * @param factorVersionId 因子版本 ID
 * @param datasetId       数据集 ID
 * @param datasetVersion  数据集版本
 * @param universe        股票池描述（index 或显式 symbols）
 * @param startDate       研究起始日（含）
 * @param endDate         研究截止日（含）
 * @param forwardPeriod   前瞻周期（交易日，1~252），用于计算未来收益
 * @param adjustmentMode  复权口径（none/qfq/hfq），须与数据集一致
 * @param preprocessing   预处理配置（可空）
 */
public record FactorResearchRunRequest(
        String factorVersionId,
        String datasetId,
        String datasetVersion,
        Map<String, Object> universe,
        LocalDate startDate,
        LocalDate endDate,
        Integer forwardPeriod,
        String adjustmentMode,
        Map<String, Object> preprocessing) { }
