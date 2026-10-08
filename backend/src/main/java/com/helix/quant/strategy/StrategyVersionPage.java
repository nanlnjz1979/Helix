package com.helix.quant.strategy;

import java.util.List;

/**
 * 策略历史版本列表结果。当前一次性返回全部版本，不做分页。
 *
 * @param items 版本摘要，按版本号倒序
 */
public record StrategyVersionPage(List<StrategyVersionSummary> items) {
}
