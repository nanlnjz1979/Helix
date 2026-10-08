package com.helix.quant.strategy;

import java.util.List;

/**
 * 策略编译结果。
 *
 * @param status      编译状态，{@code ok} 表示成功、{@code error} 表示失败
 * @param codeHash    编译通过后源码的哈希（形如 {@code sha256:...}），失败时为 {@code null}
 * @param entryPoint  实际采用的入口契约标识
 * @param symbols     源码中解析出的标的代码，失败时为空列表
 * @param diagnostics 诊断列表，失败原因记录在此
 * @param message     概述信息
 */
public record StrategyCompileResult(
        String status,
        String codeHash,
        String entryPoint,
        List<String> symbols,
        List<StrategyCompileDiagnostic> diagnostics,
        String message) {
}
