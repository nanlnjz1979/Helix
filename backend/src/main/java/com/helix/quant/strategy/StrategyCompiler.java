package com.helix.quant.strategy;

/**
 * 策略编译器契约：把用户提交的策略源码编译/校验为可执行单元。
 *
 * <p>实现可以是本地子进程（如调用 QWeSDK 的 Python 编译器），也可以是未配置时的占位实现。</p>
 */
public interface StrategyCompiler {
    /**
     * 编译策略源码。
     *
     * @param code       策略源码
     * @param entryPoint 入口契约标识
     * @return 编译结果；失败时通过 {@code status=error} 与诊断列表表达，而非抛异常
     */
    StrategyCompileResult compile(String code, String entryPoint);

    /** 编译器是否可用；默认可用，未就绪的实现应覆盖此方法返回 {@code false}。 */
    default boolean available() {
        return true;
    }
}
