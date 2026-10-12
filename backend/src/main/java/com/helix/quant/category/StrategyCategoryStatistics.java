package com.helix.quant.category;

import java.util.List;

/**
 * 策略分类的统计口径。
 *
 * <p>{@code totalStrategies} 是<b>去重后</b>被归入任意类别的策略数——同一个策略可属于多个类别，
 * 按关联行数统计会把重复计入，看起来像策略变多了。{@code averageStrategiesPerCategory} 的分母是类别总数，
 * 无类别时为 0。</p>
 */
public record StrategyCategoryStatistics(
        long totalCategories,
        long totalStrategies,
        double averageStrategiesPerCategory,
        List<Distribution> categoryDistribution) {

    public StrategyCategoryStatistics {
        categoryDistribution = categoryDistribution == null ? List.of() : List.copyOf(categoryDistribution);
    }

    /** 单个类别的直接关联策略数（用于分布图）。 */
    public record Distribution(String categoryId, String name, long strategyCount) { }
}
