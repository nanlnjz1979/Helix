package com.helix.quant.strategy;

public interface StrategyCompiler {
    StrategyCompileResult compile(String code, String entryPoint);

    default boolean available() {
        return true;
    }
}
