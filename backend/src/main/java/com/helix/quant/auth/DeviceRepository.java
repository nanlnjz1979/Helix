package com.helix.quant.auth;

import java.util.List;
import java.util.Optional;

public interface DeviceRepository {
    RegisteredDevice upsert(String userId, String platform, String installationId, String pushTokenHash,
                            String appVersion, String notificationPermission);

    List<RegisteredDevice> findActiveByUserId(String userId);

    Optional<String> findOwnerId(String deviceId);

    void revoke(String deviceId);
}
