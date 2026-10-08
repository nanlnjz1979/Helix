package com.helix.quant.notification;

import com.helix.quant.strategy.PageInfo;

import java.util.List;

/** 通知分页结果：items 为空时归一为空列表，分页元信息见 {@link PageInfo}。 */
public record NotificationPage(List<NotificationItem> items, PageInfo page) {
    public NotificationPage {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
