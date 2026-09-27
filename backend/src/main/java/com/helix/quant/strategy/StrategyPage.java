package com.helix.quant.strategy;

import java.util.List;

public record StrategyPage(List<StrategySummary> items, PageInfo page) {
}
