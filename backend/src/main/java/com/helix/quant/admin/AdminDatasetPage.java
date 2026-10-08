package com.helix.quant.admin;

import java.util.List;

/** 数据集列表分页结果；items 为不可变副本，null 归一化为空列表。 */
public record AdminDatasetPage(List<AdminDatasetSummary> items, long total) {
    public AdminDatasetPage {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
