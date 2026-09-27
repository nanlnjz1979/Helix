package com.helix.quant.backtest;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

public final class InternalRequestSignatureVerifier {
    private final String secret;

    public InternalRequestSignatureVerifier(String secret) {
        if (secret == null || secret.isBlank()) throw new IllegalArgumentException("内部签名密钥不能为空");
        this.secret = secret;
    }

    public boolean matches(String body, String signature) {
        if (signature == null || signature.isBlank()) return false;
        return MessageDigest.isEqual(sign(secret, body).getBytes(StandardCharsets.US_ASCII),
                signature.getBytes(StandardCharsets.US_ASCII));
    }

    public static String sign(String secret, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("内部请求签名失败", exception);
        }
    }
}
