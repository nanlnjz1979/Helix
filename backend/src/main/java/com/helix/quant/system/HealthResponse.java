package com.helix.quant.system;

import java.time.OffsetDateTime;

/** 健康检查响应：状态（UP）、检查时间（UTC）与应用版本。 */
public record HealthResponse(String status, OffsetDateTime checkedAt, String version) {
}
