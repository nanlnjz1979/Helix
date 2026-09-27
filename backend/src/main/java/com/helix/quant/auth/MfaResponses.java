package com.helix.quant.auth;

import java.time.OffsetDateTime;
import java.util.List;

public final class MfaResponses {
    private MfaResponses() {}

    public record MfaSetupResponse(String status, String otpauthUri, OffsetDateTime expiresAt) {}

    public record MfaEnabledResponse(String status, OffsetDateTime enabledAt,
                                      List<String> recoveryCodes) {}
}
