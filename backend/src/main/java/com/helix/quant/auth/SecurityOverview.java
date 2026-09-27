package com.helix.quant.auth;

import java.util.List;

public record SecurityOverview(
        String currentSessionId,
        MfaStatus mfa,
        List<SessionSummary> sessions,
        List<RegisteredDevice> devices) {
}
