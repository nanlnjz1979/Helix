package com.helix.quant.backtest;

import java.util.List;
import java.util.Map;

/**
 * 两次回测的对比结果。
 *
 * <p>字段：左右两侧信息（{@code left}/{@code right}）；可比性告警
 * （{@code comparabilityWarnings}，如数据集/区间/币种/基准/初始资金不一致）；
 * 参数与环境差异（{@code parameterDiff}/{@code environmentDiff}，键形如 {@code 前缀.字段}，
 * 值为 {@code {left,right}}）；对齐后的曲线序列（{@code series}，如 equityCurve/drawdownCurve）。</p>
 *
 * <p>构造时对集合字段做防御性拷贝并置为不可变，null 视为空集合。</p>
 */
public record BacktestComparison(
        BacktestComparisonSide left,
        BacktestComparisonSide right,
        List<String> comparabilityWarnings,
        Map<String, Object> parameterDiff,
        Map<String, Object> environmentDiff,
        Map<String, Object> series) {
    public BacktestComparison {
        comparabilityWarnings = comparabilityWarnings == null ? List.of() : List.copyOf(comparabilityWarnings);
        parameterDiff = parameterDiff == null ? Map.of() : Map.copyOf(parameterDiff);
        environmentDiff = environmentDiff == null ? Map.of() : Map.copyOf(environmentDiff);
        series = series == null ? Map.of() : Map.copyOf(series);
    }
}
