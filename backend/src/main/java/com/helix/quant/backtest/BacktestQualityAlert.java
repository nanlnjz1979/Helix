package com.helix.quant.backtest;

import java.util.List;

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
