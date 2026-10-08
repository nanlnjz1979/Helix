package com.helix.quant.strategy;

/**
 * 策略编译诊断项：编译/校验失败时给出的单条错误或警告。
 *
 * @param code    机器可读的错误码（如 {@code COMPILER_UNAVAILABLE}、{@code COMPILE_TIMEOUT}）
 * @param message 面向用户的中文错误说明
 * @param line    出错行号，编译器未提供时为 {@code null}
 */
public record StrategyCompileDiagnostic(String code, String message, Integer line) {
}
