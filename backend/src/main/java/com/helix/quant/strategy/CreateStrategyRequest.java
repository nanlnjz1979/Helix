package com.helix.quant.strategy;

import java.util.Map;

public record CreateStrategyRequest(
        String name,
        String description,
        String strategyType,
        String code,
        Map<String, Object> parameters) {
}
