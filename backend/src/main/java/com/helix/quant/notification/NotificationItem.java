package com.helix.quant.notification;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 单条通知视图。
 *
 * @param details 已按事件类型白名单过滤后的可读明细；构造时归一为空 Map，避免 null。
 */
public record NotificationItem(
        String id,
        String type,
        Map<String, Object> details,
        OffsetDateTime createdAt,
        boolean read) {
    public NotificationItem {
        details = details == null ? Map.of() : Map.copyOf(details);
    }
}
