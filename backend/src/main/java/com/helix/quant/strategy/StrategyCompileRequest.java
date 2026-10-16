package com.helix.quant.strategy;

/**
 * 策略编译请求体。
 *
 * @param code       待编译的策略源码
 * @param entryPoint 入口契约标识，取值 {@code qwesdk_callback_v1} 或 {@code qwesdk_script}；
 *                   历史值 {@code qwesdk_script_v1}/{@code qwesdk_script_v2} 作别名接受并归一；
 *                   为空时由调用方回退为默认入口
 */
public record StrategyCompileRequest(String code, String entryPoint) {
}
