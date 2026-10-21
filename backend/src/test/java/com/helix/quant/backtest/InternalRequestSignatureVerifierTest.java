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

    @Test
    void timestampedSignatureBindsMethodTimestampAndBody() {
        InternalRequestSignatureVerifier verifier = new InternalRequestSignatureVerifier("secret");
        String body = "{\"event\":\"running\"}";
        String signature = InternalRequestSignatureVerifier.signV2("secret", "POST", 1_760_000_000L, body);

        assertThat(verifier.matchesV2("POST", 1_760_000_000L, body, signature)).isTrue();
        // 换方法、换时间戳、换 body 都必须验不过
        assertThat(verifier.matchesV2("PUT", 1_760_000_000L, body, signature)).isFalse();
        assertThat(verifier.matchesV2("POST", 1_760_000_001L, body, signature)).isFalse();
        assertThat(verifier.matchesV2("POST", 1_760_000_000L, body + " ", signature)).isFalse();
    }

    @Test
    void timestampedSignatureIsNotTheSameAsBodyOnlySignature() {
        // 两代签名原文不同，v1 的签名不能当 v2 用，反之亦然
        InternalRequestSignatureVerifier verifier = new InternalRequestSignatureVerifier("secret");
        String body = "{}";

        assertThat(InternalRequestSignatureVerifier.signV2("secret", "POST", 1L, body))
                .isNotEqualTo(InternalRequestSignatureVerifier.sign("secret", body));
        assertThat(verifier.matchesV2("POST", 1L, body, InternalRequestSignatureVerifier.sign("secret", body)))
                .isFalse();
    }
}
