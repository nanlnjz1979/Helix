package com.helix.quant.strategy;

import java.util.Map;

/**
 * 创建策略请求体（新建与从模板派生共用）。
 *
 * @param name         策略名称，必填，最长 160 字符
 * @param description  策略描述，可选，最长 2000 字符
 * @param strategyType 策略类型标签，可选，最长 80 字符
 * @param code         策略源码，必填，UTF-8 下不超过 1 MB
 * @param parameters   策略参数表，可选，最多 200 项；其中 {@code strategyEntryPoint} 决定入口契约
 */
public record CreateStrategyRequest(
        String name,
        String description,
        String strategyType,
        String code,
        Map<String, Object> parameters) {
}
