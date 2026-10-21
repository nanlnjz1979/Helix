package com.helix.quant.backtest;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * 内部请求 HMAC-SHA256 签名工具：以共享密钥对请求体签名，输出 {@code sha256=<hex>}。
 * 校验使用常量时间比较（{@link MessageDigest#isEqual}）以规避时序侧信道；对应的请求头为
 * {@code X-Helix-Internal-Signature}。
 */
public final class InternalRequestSignatureVerifier {
    private final String secret;

    public InternalRequestSignatureVerifier(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("内部签名密钥未配置：请通过 HELIX_INTERNAL_SIGNING_SECRET 注入随机值");
        }
        this.secret = secret;
    }

    /** 校验 body 的签名是否匹配；签名为空或非法返回 false。 */
    public boolean matches(String body, String signature) {
        if (signature == null || signature.isBlank()) return false;
        return MessageDigest.isEqual(sign(secret, body).getBytes(StandardCharsets.US_ASCII),
                signature.getBytes(StandardCharsets.US_ASCII));
    }

    /** 用给定密钥对 body 计算签名，返回 {@code sha256=<hex>}；发送方与校验方须使用同一密钥。 */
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
