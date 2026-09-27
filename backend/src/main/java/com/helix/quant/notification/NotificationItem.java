package com.helix.quant.notification;

import java.time.OffsetDateTime;

public record NotificationItem(
        String id,
        String type,
        OffsetDateTime createdAt,
        boolean read) {
}
