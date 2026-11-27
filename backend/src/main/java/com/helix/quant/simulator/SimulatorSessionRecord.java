package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 模拟会话的持久化记录，是模拟交易的聚合根。
 *
 * <p>状态机：{@code CREATED → RUNNING ⇄ PAUSED → STOPPED}；仅 RUNNING 会话可推进或 catch-up。</p>
 *
 * <p>策略代码在创建时从来源回测快照冻结，之后不再变化；{@code portfolioState} 与
 * {@code portfolioStateVersion} 构成组合状态的乐观锁，每次成功推进版本 +1。</p>
 */
public record SimulatorSessionRecord(
        String id,
        String ownerId,
        String strategyVersionId,
        String sourceBacktestRunId,
        // 会话状态机见类注释
        String status,
        String entryPoint,
        Map<String, Object> dataset,
        List<String> symbols,
        Map<String, Object> costModel,
        Map<String, Object> riskRuleSet,
        String strategyCode,
        String strategyCodeHash,
        BigDecimal initialCapital,
        LocalDate startDate,
        LocalDate asofDate,
        // 组合状态快照（现金/持仓等），推进成功时随版本号一起更新
        Map<String, Object> portfolioState,
        // 乐观锁版本，初始 0，每次成功推进 +1
        long portfolioStateVersion,
        String qwesdkVersion,
        String agreementVersion,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        String sourceStrategyName,
        LocalDate sourceDateRangeStart,
        LocalDate sourceDateRangeEnd,
        Map<String, Object> parameters,
        Map<String, Object> dataExtraction,
        String benchmark,
        String executionAdjustmentMode) {

    public SimulatorSessionRecord(
            String id,
            String ownerId,
            String strategyVersionId,
            String sourceBacktestRunId,
            String status,
            String entryPoint,
            Map<String, Object> dataset,
            List<String> symbols,
            Map<String, Object> costModel,
            Map<String, Object> riskRuleSet,
            String strategyCode,
            String strategyCodeHash,
            BigDecimal initialCapital,
            LocalDate startDate,
            LocalDate asofDate,
            Map<String, Object> portfolioState,
            long portfolioStateVersion,
            String qwesdkVersion,
            String agreementVersion,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            String sourceStrategyName,
            LocalDate sourceDateRangeStart,
            LocalDate sourceDateRangeEnd) {
        this(id, ownerId, strategyVersionId, sourceBacktestRunId, status, entryPoint,
                dataset, symbols, costModel, riskRuleSet, strategyCode, strategyCodeHash,
                initialCapital, startDate, asofDate, portfolioState, portfolioStateVersion,
                qwesdkVersion, agreementVersion, createdAt, updatedAt, sourceStrategyName,
                sourceDateRangeStart, sourceDateRangeEnd, Map.of(), Map.of(), null, null);
    }
}
