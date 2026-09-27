package com.helix.quant.auth;

import java.time.Instant;

public interface TotpProvider {
    String generateSecret();

    String buildUri(String issuer, String account, String secret);

    boolean matches(String secret, String code, Instant now);
}
