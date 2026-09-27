package com.helix.quant.admin;

import java.util.List;

public record AdminDatasetPage(List<AdminDatasetSummary> items, long total) {
    public AdminDatasetPage {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
