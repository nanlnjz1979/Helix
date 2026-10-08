package com.helix.quant.factor;

import java.time.LocalDate;

/**
 * 因子组合回测运行请求。
 *
 * @param rebalanceFrequency 调仓频率（daily/weekly/monthly），缺省 monthly
 * @param holdingCount       持股数量（1~200），缺省 30
 * @param weighting          权重方式，首版仅支持 equal
 * @param benchmark          基准指数代码，首版仅支持 000300
 */
public record FactorPortfolioRunRequest(
        String factorVersionId,
        String datasetId,
        String datasetVersion,
        LocalDate startDate,
        LocalDate endDate,
        String adjustmentMode,
        String rebalanceFrequency,
        Integer holdingCount,
        String weighting,
        String benchmark) { }
