package com.helix.quant.strategy;

import java.util.List;
import java.util.Map;

/**
 * 创建策略请求体（新建与从模板派生共用）。
 *
 * @param name         策略名称，必填，最长 160 字符
 * @param description  策略描述，可选，最长 2000 字符
 * @param strategyType 策略类型标签，可选，最长 80 字符；已废弃，保留仅为兼容旧客户端
 * @param code         策略源码，必填，UTF-8 下不超过 1 MB
 * @param parameters   策略参数表，可选，最多 200 项；其中 {@code strategyEntryPoint} 决定入口契约
 * @param categoryIds  策略分类 ID 列表，可选；由用户在创建时选择，落 {@code strategy_category_assignments}
 */
public record CreateStrategyRequest(
        String name,
        String description,
        String strategyType,
        String code,
        Map<String, Object> parameters,
        List<String> categoryIds) {

    /** 兼容构造：不带分类（模板派生等内部调用方）。 */
    public CreateStrategyRequest(String name, String description, String strategyType, String code,
                                 Map<String, Object> parameters) {
        this(name, description, strategyType, code, parameters, null);
    }
}
