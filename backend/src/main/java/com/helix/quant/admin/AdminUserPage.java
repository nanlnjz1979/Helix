package com.helix.quant.admin;

import com.helix.quant.strategy.PageInfo;

import java.util.List;

public record AdminUserPage(List<AdminUserSummary> items, PageInfo page) {
    public AdminUserPage {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
