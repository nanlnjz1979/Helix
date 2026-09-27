package com.helix.quant.notification;

import com.helix.quant.strategy.PageInfo;

import java.util.List;

public record NotificationPage(List<NotificationItem> items, PageInfo page) {
    public NotificationPage {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
