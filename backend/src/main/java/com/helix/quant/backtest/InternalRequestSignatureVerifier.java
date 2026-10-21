package com.helix.quant.backtest;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * 内部请求 HMAC-SHA256 签名工具：以共享密钥签名，输出 {@code sha256=<hex>}。
 * 校验使用常量时间比较（{@link MessageDigest#isEqual}）以规避时序侧信道；对应的请求头为
 * {@code X-Helix-Internal-Signature}。
 *
 * <p>两代签名并存：</p>
 * <ul>
 *   <li>v1（兼容）只签 body。body 相同则签名相同，抓到一个请求就能无限重放。</li>
 *   <li>v2 签 {@code method + "\n" + timestamp + "\n" + body}，时间戳来自
 *       {@code X-Helix-Internal-Timestamp}。时间戳进了签名原文，攻击者改不动；
 *       校验方再卡一个时间窗，过期请求即失效。</li>
 * </ul>
 *
 * <p>v2 没有把 path 纳入签名原文：回调基地址可能带反向代理前缀（如 {@code https://host/helix}），
 * 网关签的路径与容器里 {@code getRequestURI()} 看到的路径不一定一致，绑上反而会误伤。
 * 防重放真正起作用的是时间戳，路径混淆属于更弱的威胁。</p>
 */
public final class InternalRequestSignatureVerifier {
    /** 携带 UTC 秒级时间戳的请求头；出现该头即按 v2 校验。 */
    public static final String TIMESTAMP_HEADER = "X-Helix-Internal-Timestamp";
    /** 时间戳允许的时钟偏差（秒）。超过即视为过期或伪造。 */
    public static final long MAX_SKEW_SECONDS = 300;

    private final String secret;

    public InternalRequestSignatureVerifier(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("内部签名密钥未配置：请通过 HELIX_INTERNAL_SIGNING_SECRET 注入随机值");
        }
        this.secret = secret;
    }

    /** v1：校验 body 的签名是否匹配；签名为空或非法返回 false。 */
    public boolean matches(String body, String signature) {
        return matchesSignature(sign(secret, body), signature);
    }

    /** v2：校验 method + timestamp + body 的签名是否匹配。 */
    public boolean matchesV2(String method, long timestampSeconds, String body, String signature) {
        return matchesSignature(signV2(secret, method, timestampSeconds, body), signature);
    }

    /** v1：用给定密钥对 body 计算签名；发送方与校验方须使用同一密钥。 */
    public static String sign(String secret, String body) {
        return hmac(secret, body);
    }

    /** v2：对 {@code method + "\n" + timestamp + "\n" + body} 计算签名。 */
    public static String signV2(String secret, String method, long timestampSeconds, String body) {
        String canonical = (method == null ? "" : method.toUpperCase(java.util.Locale.ROOT))
                + "\n" + timestampSeconds + "\n" + (body == null ? "" : body);
        return hmac(secret, canonical);
    }

    private static boolean matchesSignature(String expected, String provided) {
        if (provided == null || provided.isBlank()) return false;
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                provided.getBytes(StandardCharsets.US_ASCII));
    }

    private static String hmac(String secret, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "sha256=" + HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("内部请求签名失败", exception);
        }
    }
}
