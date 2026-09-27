package com.helix.quant.backtest;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InternalRequestSignatureVerifierTest {
    @Test
    void acceptsOnlyMatchingHmacSignature() {
        InternalRequestSignatureVerifier verifier = new InternalRequestSignatureVerifier("secret");
        String body = "{\"event\":\"running\"}";
        String signature = InternalRequestSignatureVerifier.sign("secret", body);

        assertThat(verifier.matches(body, signature)).isTrue();
        assertThat(verifier.matches(body + " ", signature)).isFalse();
        assertThat(verifier.matches(body, InternalRequestSignatureVerifier.sign("wrong", body))).isFalse();
    }
}
