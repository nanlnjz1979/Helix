package com.helix.quant.admin;

import java.util.List;

/**
 * 数据集列表分页结果；items 为不可变副本，null 归一化为空列表。
 *
 * <p>采用 offset 分页（{@code page} 1-based、{@code pageSize}），{@code total} 为满足筛选条件的全量条数。
 * 与 {@code PageInfo}（游标形态、total 为本次条数）不同：数据集列表需要按复合优先级排序（生命周期→质量→更新时间），
 * 排序键不是单列单调键，游标分页难以稳定表达，故本列表独立采用 offset 分页并在此显式说明。
 */
public record AdminDatasetPage(List<AdminDatasetSummary> items, long total, int page, int pageSize) {
    public AdminDatasetPage {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
