package com.helix.quant.auth;

import java.time.OffsetDateTime;

public record RegisteredDevice(
        String deviceId,
        String platform,
        String installationId,
        String appVersion,
        String notificationPermission,
        OffsetDateTime registeredAt,
        OffsetDateTime updatedAt) {
}
