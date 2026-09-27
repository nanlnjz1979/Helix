package com.helix.quant.auth;

public record DeviceRegistrationRequest(
        String platform,
        String installationId,
        String pushToken,
        String appVersion,
        String notificationPermission) {
}
