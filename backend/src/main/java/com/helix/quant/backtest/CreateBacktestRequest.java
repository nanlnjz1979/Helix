package com.helix.quant.backtest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 创建回测请求体。
 *
 * <p>strategyVersionId 指向策略版本；parameters 为用户参数（按策略 parameterSchema 校验）；
 * symbols 为股票池（可空，空表示由策略/数据集决定，元素须匹配安全股票代码格式）；
 * dataset 指定数据集 id/version/manifestHash/adjustmentMode；dateRange 为回测区间（闭区间）；
 * initialCapital 为初始资金（须 &gt; 0）；benchmark 为基准；costModelVersionId/riskRuleSetVersionId 可选；
 * strategyEntryPoint 为策略入口，默认 {@code qwesdk_callback_v1}。
 *
 * <p>{@code executionAdjustmentMode} 是执行口径（成交价与账本），与 {@code dataset.adjustmentMode}
 * 所代表的信号/读取口径分开：{@code qwesdk_callback_v1} 固定为 {@code none}（raw），
 * 脚本入口为空时才由策略源码推导（调用了成对读取面板即 {@code none}），否则等于信号口径；
 * 显式给出的值必须与生效口径一致，否则拒绝。
 *
 * <p>保留的旧构造器（无 symbols / 无 entryPoint）为兼容既有调用方，缺省 symbols 为 {@code ["000001.SZ"]}。
 */
public record CreateBacktestRequest(
        String strategyVersionId,
        Map<String, Object> parameters,
        List<String> symbols,
        Dataset dataset,
        DateRange dateRange,
        BigDecimal initialCapital,
        String benchmark,
        String costModelVersionId,
        String riskRuleSetVersionId,
        String strategyEntryPoint,
        String executionAdjustmentMode,
        Map<String, Object> stockPool,
        List<AuxiliaryDatasetSummary> auxiliaryComponents) {

    public CreateBacktestRequest(String strategyVersionId, Map<String, Object> parameters, Dataset dataset,
                                 DateRange dateRange, BigDecimal initialCapital, String benchmark,
                                 String costModelVersionId, String riskRuleSetVersionId) {
        this(strategyVersionId, parameters, List.of("000001.SZ"), dataset, dateRange, initialCapital, benchmark,
                costModelVersionId, riskRuleSetVersionId, "qwesdk_callback_v1", null, null, null);
    }

    public CreateBacktestRequest(String strategyVersionId, Map<String, Object> parameters, List<String> symbols,
                                 Dataset dataset, DateRange dateRange, BigDecimal initialCapital, String benchmark,
                                 String costModelVersionId, String riskRuleSetVersionId) {
        this(strategyVersionId, parameters, symbols, dataset, dateRange, initialCapital, benchmark,
                costModelVersionId, riskRuleSetVersionId, "qwesdk_callback_v1", null, null, null);
    }

    /** 兼容构造器：不传执行口径时沿用旧语义（执行口径等于信号口径）。 */
    public CreateBacktestRequest(String strategyVersionId, Map<String, Object> parameters, List<String> symbols,
                                 Dataset dataset, DateRange dateRange, BigDecimal initialCapital, String benchmark,
                                 String costModelVersionId, String riskRuleSetVersionId, String strategyEntryPoint) {
        this(strategyVersionId, parameters, symbols, dataset, dateRange, initialCapital, benchmark,
                costModelVersionId, riskRuleSetVersionId, strategyEntryPoint, null, null, null);
    }

    /** Compatibility constructor for requests created before stock pools and auxiliary data were frozen. */
    public CreateBacktestRequest(String strategyVersionId, Map<String, Object> parameters, List<String> symbols,
                                 Dataset dataset, DateRange dateRange, BigDecimal initialCapital, String benchmark,
                                 String costModelVersionId, String riskRuleSetVersionId,
                                 String strategyEntryPoint, String executionAdjustmentMode) {
        this(strategyVersionId, parameters, symbols, dataset, dateRange, initialCapital, benchmark,
                costModelVersionId, riskRuleSetVersionId, strategyEntryPoint, executionAdjustmentMode, null, null);
    }

    public record Dataset(String id, String version, String manifestHash, String adjustmentMode) {
    }

    public record DateRange(LocalDate start, LocalDate end) {
    }
}
