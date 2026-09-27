package com.helix.quant.auth;

import dev.samstevens.totp.code.CodeGenerator;
import dev.samstevens.totp.code.DefaultCodeGenerator;
import dev.samstevens.totp.code.DefaultCodeVerifier;
import dev.samstevens.totp.code.HashingAlgorithm;
import dev.samstevens.totp.qr.QrData;
import dev.samstevens.totp.secret.DefaultSecretGenerator;
import dev.samstevens.totp.secret.SecretGenerator;
import dev.samstevens.totp.time.TimeProvider;

import java.time.Instant;

public final class LibraryTotpProvider implements TotpProvider {
    private final SecretGenerator secrets = new DefaultSecretGenerator();
    private final CodeGenerator codes = new DefaultCodeGenerator();

    @Override
    public String generateSecret() {
        return secrets.generate();
    }

    @Override
    public String buildUri(String issuer, String account, String secret) {
        return new QrData.Builder()
                .label(account)
                .secret(secret)
                .issuer(issuer)
                .algorithm(HashingAlgorithm.SHA1)
                .digits(6)
                .period(30)
                .build()
                .getUri();
    }

    @Override
    public boolean matches(String secret, String code, Instant now) {
        if (secret == null || code == null || !code.matches("\\d{6}")) return false;
        TimeProvider fixedTime = () -> now.getEpochSecond();
        return new DefaultCodeVerifier(codes, fixedTime).isValidCode(secret, code);
    }
}
