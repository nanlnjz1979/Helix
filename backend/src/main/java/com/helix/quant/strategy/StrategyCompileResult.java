package com.helix.quant.strategy;

import java.util.List;

/**
 * 策略编译结果。
 *
 * @param status                  编译状态，{@code ok} 表示成功、{@code error} 表示失败
 * @param codeHash                编译通过后源码的哈希（形如 {@code sha256:...}），失败时为 {@code null}
 * @param entryPoint              实际采用的入口契约标识
 * @param symbols                 源码中解析出的标的代码，失败时为空列表
 * @param diagnostics             诊断列表，失败原因记录在此
 * @param message                 概述信息
 * @param executionAdjustmentMode 由源码推导出的执行口径：{@code none} 表示双口径
 *                                （复权信号 + 不复权成交），{@code null} 表示未声明，
 *                                沿用「执行口径等于信号口径」的旧语义
 */
public record StrategyCompileResult(
        String status,
        String codeHash,
        String entryPoint,
        List<String> symbols,
        List<StrategyCompileDiagnostic> diagnostics,
        String message,
        String executionAdjustmentMode) {

    /** 兼容构造器：不含推导出的执行口径，供不关心双口径的调用方与测试使用。 */
    public StrategyCompileResult(String status, String codeHash, String entryPoint, List<String> symbols,
                                 List<StrategyCompileDiagnostic> diagnostics, String message) {
        this(status, codeHash, entryPoint, symbols, diagnostics, message, null);
    }
}
