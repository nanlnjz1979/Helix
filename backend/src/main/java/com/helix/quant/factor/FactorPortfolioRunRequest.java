package com.helix.quant.factor;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 因子组合回测运行请求。
 *
 * @param universe           股票池描述（index 或显式 symbols）；缺省时兼容旧调用的全市场快照
 * @param rebalanceFrequency 调仓频率（daily/weekly/monthly），缺省 monthly
 * @param holdingCount       持股数量（1~200），缺省 30
 * @param weighting          权重方式，首版仅支持 equal
 * @param benchmark          基准指数代码，首版仅支持 000300
 * @param costModel          收益口径：none（毛收益）或 cn_a_share（A 股成本模型）
 * @param execution          A 股成交、费用、资金、整手和成交量约束
 * @param walkForward        Walk-forward 样本外验证参数
 * @param acceptance         年化收益目标、窗口数与成本模型验收条件
 * @param financialDatasetId      财务辅助数据集 ID（可空）。因子表达式含 fin_ 字段时必填。
 * @param financialDatasetVersion 财务辅助数据集版本（可空）
 */
public record FactorPortfolioRunRequest(
        String factorVersionId,
        String datasetId,
        String datasetVersion,
        Map<String, Object> universe,
        LocalDate startDate,
        LocalDate endDate,
        String adjustmentMode,
        String rebalanceFrequency,
        Integer holdingCount,
        String weighting,
        String benchmark,
        String costModel,
        Execution execution,
        WalkForward walkForward,
        Acceptance acceptance,
        String financialDatasetId,
        String financialDatasetVersion) {

    /** 兼容旧调用方的十参数构造器；新增字段缺省时保持历史毛收益单段回测。 */
    public FactorPortfolioRunRequest(String factorVersionId, String datasetId, String datasetVersion,
                                     LocalDate startDate, LocalDate endDate, String adjustmentMode,
                                     String rebalanceFrequency, Integer holdingCount, String weighting,
                                     String benchmark) {
        this(factorVersionId, datasetId, datasetVersion, null, startDate, endDate, adjustmentMode,
                rebalanceFrequency, holdingCount, weighting, benchmark, null, null, null, null,
                null, null);
    }

    /** 兼容已冻结旧请求的十四参数构造器；未显式股票池时保留历史全市场语义。 */
    public FactorPortfolioRunRequest(String factorVersionId, String datasetId, String datasetVersion,
                                     LocalDate startDate, LocalDate endDate, String adjustmentMode,
                                     String rebalanceFrequency, Integer holdingCount, String weighting,
                                     String benchmark, String costModel, Execution execution,
                                     WalkForward walkForward, Acceptance acceptance) {
        this(factorVersionId, datasetId, datasetVersion, null, startDate, endDate, adjustmentMode,
                rebalanceFrequency, holdingCount, weighting, benchmark, costModel, execution, walkForward,
                acceptance, null, null);
    }

    /** 兼容已带股票池的十五参数构造器；财务数据集缺省为不启用。 */
    public FactorPortfolioRunRequest(String factorVersionId, String datasetId, String datasetVersion,
                                     Map<String, Object> universe, LocalDate startDate, LocalDate endDate,
                                     String adjustmentMode, String rebalanceFrequency, Integer holdingCount,
                                     String weighting, String benchmark, String costModel,
                                     Execution execution, WalkForward walkForward, Acceptance acceptance) {
        this(factorVersionId, datasetId, datasetVersion, universe, startDate, endDate, adjustmentMode,
                rebalanceFrequency, holdingCount, weighting, benchmark, costModel, execution, walkForward,
                acceptance, null, null);
    }

    /** A 股成交与成本假设；所有金额单位均为人民币。 */
    public record Execution(
            Double initialCapital,
            Double commissionRate,
            Double minimumCommission,
            Double stampDutyRate,
            Double transferFeeRate,
            Integer lotSize,
            Double slippageBps,
            Double maxVolumeParticipation) { }

    /** 滚动训练、样本外验证和参数搜索范围。 */
    public record WalkForward(
            Boolean enabled,
            Integer trainingMonths,
            Integer validationMonths,
            Integer stepMonths,
            List<Integer> candidateHoldingCounts,
            List<String> candidateRebalanceFrequencies) { }

    /** 验收目标仅用于判断是否达到目标，不构成收益承诺。 */
    public record Acceptance(
            Double targetAnnualizedReturn,
            Integer minimumWalkForwardWindows,
            Boolean requireCostModel) { }
}
