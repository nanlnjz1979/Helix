package com.helix.quant.strategy;

import java.util.List;

/**
 * 策略列表分页结果。
 *
 * @param items 当前页的策略摘要
 * @param page  分页元信息
 */
public record StrategyPage(List<StrategySummary> items, PageInfo page) {
}
