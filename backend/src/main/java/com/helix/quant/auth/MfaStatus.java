package com.helix.quant.auth;

import java.time.OffsetDateTime;

public record MfaStatus(boolean enabled, OffsetDateTime enabledAt) {
}
