package com.helix.quant.admin;

import java.time.OffsetDateTime;

public record AdminUserDeviceSummary(
        String deviceId,
        String platform,
        String appVersion,
        OffsetDateTime registeredAt,
        OffsetDateTime updatedAt) {
}
