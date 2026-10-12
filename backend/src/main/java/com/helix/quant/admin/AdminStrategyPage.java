package com.helix.quant.admin;

import java.util.List;

/**
 * 管理端策略分页结果；采用 offset 分页（{@code page} 1-based、{@code pageSize}），{@code total} 为满足筛选条件的全量条数。
 *
 * <p>与 {@code StrategyPage}（游标形态 {@code {items, page: PageInfo}}）不同——本列表按 {@code updated_at DESC, id DESC}
 * 稳定排序，与数据集管理页一样采用 offset 分页并在此显式说明。</p>
 */
public record AdminStrategyPage(List<AdminStrategySummary> items, long total, int page, int pageSize) {
    public AdminStrategyPage {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
