package com.helix.quant.auth;

import java.time.OffsetDateTime;

/**
 * 已注册设备视图（不含推送令牌明文，仅用于展示）。
 * installationId 为客户端安装实例标识；notificationPermission 为系统通知授权状态。
 */
public record RegisteredDevice(
        String deviceId,
        String platform,
        String installationId,
        String appVersion,
        String notificationPermission,
        OffsetDateTime registeredAt,
        OffsetDateTime updatedAt) {
}
