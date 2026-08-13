package com.helix.quant.system;

import java.time.OffsetDateTime;

public record HealthResponse(String status, OffsetDateTime checkedAt, String version) {
}
