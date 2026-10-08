package com.helix.quant.admin;

import java.time.OffsetDateTime;

/** 用户详情中的单台设备摘要（仅未撤销设备）。 */
public record AdminUserDeviceSummary(
        String deviceId,
        String platform,
        String appVersion,
        OffsetDateTime registeredAt,
        OffsetDateTime updatedAt) {
}
