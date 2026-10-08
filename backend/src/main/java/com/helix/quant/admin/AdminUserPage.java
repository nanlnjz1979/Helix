package com.helix.quant.admin;

import com.helix.quant.strategy.PageInfo;

import java.util.List;

/** 用户列表分页结果；items 为不可变副本，null 归一化为空列表。 */
public record AdminUserPage(List<AdminUserSummary> items, PageInfo page) {
    public AdminUserPage {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
