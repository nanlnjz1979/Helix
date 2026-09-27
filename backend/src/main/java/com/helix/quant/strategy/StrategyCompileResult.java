package com.helix.quant.strategy;

import java.util.List;

public record StrategyCompileResult(
        String status,
        String codeHash,
        String entryPoint,
        List<String> symbols,
        List<StrategyCompileDiagnostic> diagnostics,
        String message) {
}
