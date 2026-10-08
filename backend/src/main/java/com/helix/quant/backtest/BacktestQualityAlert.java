package com.helix.quant.backtest;

import java.util.List;

/**
 * 数据质量告警项。
 *
 * <p>构造时兜底：{@code code} 缺省 "UNKNOWN"，{@code severity} 缺省 "warning"，
 * {@code message} 缺省取 code；symbols/dates 列表不可变。</p>
 */
public record BacktestQualityAlert(String code, String severity, String message,
                                   String impact, List<String> symbols, List<String> dates) {
    public BacktestQualityAlert {
        code = code == null || code.isBlank() ? "UNKNOWN" : code;
        severity = severity == null || severity.isBlank() ? "warning" : severity;
        message = message == null || message.isBlank() ? code : message;
        symbols = symbols == null ? List.of() : List.copyOf(symbols);
        dates = dates == null ? List.of() : List.copyOf(dates);
    }
}
