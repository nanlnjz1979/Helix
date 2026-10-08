package com.helix.quant.simulator;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 模拟会话的风险规则评估器：依据会话的 {@code riskRuleSet} 检查推进后的组合状态。
 *
 * <p>当前支持两类规则：{@code maxDrawdownPct}（回撤阈值，critical，可选 {@code pauseOnBreach}
 * 决定命中后是否暂停会话）与 {@code maxPositionWeight}（单标的权重阈值，warning）。
 * 阈值均为小数比率口径（如 0.2 表示 20%）。规则缺失或初始资金非法时直接返回空列表。</p>
 */
@Component
public class SimulatorRiskEvaluator {
    /**
     * 单条风险发现。
     *
     * @param severity 严重级别（critical / warning）
     * @param pauseSession 命中后是否需要暂停会话
     */
    public record RiskFinding(String severity, String code, String message, boolean pauseSession) {
    }

    /**
     * 评估组合状态，返回命中的风险发现（无命中返回空列表）。
     *
     * @param portfolioState 组合状态（含 positions 映射）；为空时跳过持仓权重检查
     * @param totalValue 组合总市值；为空或非正时不做任何评估
     */
    public List<RiskFinding> evaluate(SimulatorSessionRecord session, Map<String, Object> portfolioState,
                                      BigDecimal totalValue) {
        Map<String, Object> rules = flattenRules(session.riskRuleSet());
        List<RiskFinding> findings = new ArrayList<>();
        if (rules.isEmpty() || totalValue == null || session.initialCapital() == null
                || session.initialCapital().signum() <= 0) {
            return findings;
        }

        BigDecimal maxDrawdownPct = decimal(rules.get("maxDrawdownPct"));
        if (maxDrawdownPct != null && maxDrawdownPct.signum() > 0) {
            BigDecimal drawdown = session.initialCapital().subtract(totalValue)
                    .divide(session.initialCapital(), 8, RoundingMode.HALF_UP);
            if (drawdown.compareTo(maxDrawdownPct) > 0) {
                boolean pause = booleanOrDefault(rules.get("pauseOnBreach"), true);
                findings.add(new RiskFinding(
                        "critical",
                        "MAX_DRAWDOWN_BREACH",
                        "回撤 " + drawdown + " 超过阈值 " + maxDrawdownPct,
                        pause));
            }
        }

        BigDecimal maxPositionWeight = decimal(rules.get("maxPositionWeight"));
        if (maxPositionWeight != null && maxPositionWeight.signum() > 0 && portfolioState != null
                && totalValue.signum() > 0) {
            Object rawPositions = portfolioState.get("positions");
            if (rawPositions instanceof Map<?, ?> positions) {
                for (Map.Entry<?, ?> entry : positions.entrySet()) {
                    if (!(entry.getValue() instanceof Map<?, ?> info)) {
                        continue;
                    }
                    BigDecimal qty = decimal(info.get("volume"));
                    BigDecimal avg = decimal(info.containsKey("avgPrice") ? info.get("avgPrice") : info.get("avg_price"));
                    if (qty == null || avg == null) {
                        continue;
                    }
                    BigDecimal weight = qty.multiply(avg).divide(totalValue, 8, RoundingMode.HALF_UP);
                    if (weight.compareTo(maxPositionWeight) > 0) {
                        findings.add(new RiskFinding(
                                "warning",
                                "MAX_POSITION_WEIGHT",
                                "标的 " + entry.getKey() + " 权重 " + weight + " 超过阈值 " + maxPositionWeight,
                                false));
                    }
                }
            }
        }
        return findings;
    }

    /** 将 riskRuleSet 中嵌套的 {@code snapshot} 字段摊平到顶层，便于按扁平键取值。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> flattenRules(Map<String, Object> riskRuleSet) {
        if (riskRuleSet == null || riskRuleSet.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> flat = new LinkedHashMap<>(riskRuleSet);
        Object snapshot = riskRuleSet.get("snapshot");
        if (snapshot instanceof Map<?, ?> nested) {
            nested.forEach((key, value) -> {
                if (key instanceof String text) {
                    flat.put(text, value);
                }
            });
        }
        return flat;
    }

    private static BigDecimal decimal(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static boolean booleanOrDefault(Object value, boolean fallback) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value == null) {
            return fallback;
        }
        return Boolean.parseBoolean(String.valueOf(value));
    }
}
