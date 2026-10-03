package com.helix.quant.simulator;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class SimulatorRiskEvaluator {
    public record RiskFinding(String severity, String code, String message, boolean pauseSession) {
    }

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
