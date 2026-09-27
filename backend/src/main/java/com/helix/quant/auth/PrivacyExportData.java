package com.helix.quant.auth;

import java.util.List;

public record PrivacyExportData(UserRecord user, MfaStatus mfa,
                                List<SessionSummary> sessions,
                                List<RegisteredDevice> devices) {
}
